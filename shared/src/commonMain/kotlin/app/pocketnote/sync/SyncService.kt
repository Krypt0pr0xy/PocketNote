package app.pocketnote.sync

import app.pocketnote.crypto.Crypto
import app.pocketnote.data.Item
import app.pocketnote.data.JsonCfg
import app.pocketnote.data.Store
import app.pocketnote.data.Vault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import app.pocketnote.platform.ConnectFailedException
import app.pocketnote.platform.LockedMap
import app.pocketnote.platform.Net
import app.pocketnote.platform.NetException
import app.pocketnote.platform.NetTimeoutException
import app.pocketnote.platform.TcpServer
import app.pocketnote.platform.TcpSocket
import app.pocketnote.platform.UdpSocket
import app.pocketnote.platform.b64url
import app.pocketnote.platform.ioDispatcher
import app.pocketnote.platform.nowMs
import app.pocketnote.platform.parseIp
import app.pocketnote.platform.tcpConnect
import app.pocketnote.platform.tcpListen
import app.pocketnote.platform.udpBind
import app.pocketnote.platform.unb64
import kotlin.concurrent.Volatile
import kotlinx.coroutines.sync.Semaphore

/** Gerät im Kopplungsmodus, gefunden im Netz. */
data class PairOffer(val deviceId: String, val name: String, val host: String, val port: Int, val seen: Long)

data class SyncStatus(
    val running: Boolean = false,
    /** Gerät-ID -> Zeitpunkt der letzten Ankündigung (nur Geräte derselben Person). */
    val online: Map<String, Long> = emptyMap(),
    val syncing: Set<String> = emptySet(),
    val lastError: String? = null,
    val pairingCode: String? = null,
    /** QR-Geheimnis der aktiven Einladung (Base64url), nur für den QR-Code. */
    val pairingSecret: String? = null,
    val pairingExpires: Long = 0,
    val offers: List<PairOffer> = emptyList(),
    val tcpPort: Int = 0,
    val lastSyncAt: Long = 0,
    val lastReceived: Int = 0,
)

/**
 * Peer-to-peer-Synchronisation im lokalen Netz, ohne Server.
 * 1. Jedes Gerät kündigt sich alle paar Sekunden per UDP-Broadcast an (mit dem Tresorschlüssel verschlüsselt).
 * 2. Erkennt ein Gerät eine gültige Ankündigung eines eigenen Geräts mit anderem Notizenstand,
 *    baut es eine TCP-Verbindung auf: Handshake ([SecureChannel], hybrid X25519 + ML-KEM) + verschlüsselter Abgleich.
 * 3. Abgleich über Versionsvektoren: jede Seite schickt nur, was der anderen fehlt.
 * Geräte anderer Personen (anderer Tresor) werden ignoriert: ihre Ankündigungen lassen sich nicht entschlüsseln
 * und ihr Handshake scheitert.
 * Schutz gegen Missbrauch: nur lokale/private Adressen (oder eingetragene Adressen), höchstens
 * [MAX_CONN] gleichzeitige Verbindungen, Sperre einer Adresse nach fehlgeschlagenem Handshake,
 * Prüfung aller empfangenen Einträge.
 */
class SyncService(
    private val store: Store,
    private val scope: CoroutineScope,
    private val platform: String,
    /** Android: WLAN-Multicast-Sperre halten, solange der Sync läuft. */
    private val onStart: () -> Unit = {},
    private val onStop: () -> Unit = {},
) {
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status

    @Volatile private var udp: UdpSocket? = null
    @Volatile private var server: TcpServer? = null
    private var jobs = mutableListOf<Job>()
    private fun io(block: () -> Unit) { scope.launch(ioDispatcher) { block() } }
    private val busy = LockedMap<String, Boolean>()
    private val backoff = LockedMap<String, Long>()
    private val connSlots = Semaphore(MAX_CONN)
    private val perIp = LockedMap<String, Int>()
    private val blocked = LockedMap<String, Long>()
    /** Letzte Zeit (ms) je Gerät aus Ankündigungen: ältere/wiederholte Pakete verwerfen. */
    private val lastAnnounce = LockedMap<String, Long>()
    /** Zuletzt angekündigte Adresse je Gerät (erst nach erfolgreichem Abgleich dauerhaft gespeichert). */
    private val announced = LockedMap<String, String>()
    @Volatile private var manualAddrs: Set<String> = emptySet()
    @Volatile private var manualResolvedAt = 0L
    @Volatile private var offer: Pairing.Offer? = null
    @Volatile private var stateHash: ByteArray = ByteArray(32)
    @Volatile private var stateDirty = true

    /** Nach dem Beitritt: mit diesem Gerät sofort abgleichen. */
    var onJoined: (() -> Unit)? = null

    private fun vaultKey(): ByteArray? = store.vault?.let { unb64(it.key) }

    fun start() {
        if (_status.value.running) return
        onStart()
        _status.update { it.copy(running = true, lastError = null) }
        val ss = tcpListen(Discovery.TCP_PORT)
        server = ss
        _status.update { it.copy(tcpPort = ss?.localPort ?: 0) }
        udp = runCatching { udpBind(Discovery.UDP_PORT) }
            .getOrElse { e -> _status.update { it.copy(lastError = "UDP: ${e.message}") }; null }

        ss?.let { s -> io { acceptLoop(s) } }
        udp?.let { u -> io { receiveLoop(u) } }
        jobs += scope.launch(ioDispatcher) {
            while (isActive) {
                announce()
                pruneOnline()
                delay(3000)
            }
        }
        jobs += scope.launch(ioDispatcher) {
            delay(2000)
            while (isActive) {
                for (p in store.settings.manualPeers) syncManual(p)
                delay(20_000)
            }
        }
    }

    fun stop() {
        jobs.forEach { it.cancel() }; jobs.clear()
        runCatching { udp?.close() }; runCatching { server?.close() }
        udp = null; server = null
        _status.update { SyncStatus() }
        onStop()
    }

    /** Lokale Änderung: neuen Stand sofort ankündigen. */
    fun localChanged() {
        stateDirty = true
        scope.launch(ioDispatcher) { announce() }
    }

    private fun currentState(): ByteArray {
        if (stateDirty) {
            stateDirty = false
            val m = store.manifest().entries.sortedBy { it.key }
            val sb = StringBuilder()
            for ((id, vv) in m) { sb.append(id).append('='); vv.entries.sortedBy { it.key }.forEach { (k, v) -> sb.append(k).append(':').append(v).append(',') }; sb.append(';') }
            sb.append("|files:"); store.attachmentNames().sorted().forEach { sb.append(it).append(',') }
            stateHash = Crypto.sha256(sb.toString().encodeToByteArray())
        }
        return stateHash
    }

    private fun announce() {
        val u = udp ?: return
        val key = vaultKey()
        val disc = key?.let { Discovery.discoveryKey(it) }
        val o = offer
        val pairing = o != null && o.active()
        if (o != null && !pairing) { offer = null; _status.update { it.copy(pairingCode = null, pairingSecret = null) } }
        val port = server?.localPort ?: 0
        val pkts = listOfNotNull(
            disc?.let { Discovery.encodeMember(store.device.id, port, it, currentState()) },
            if (pairing) Discovery.encodePairing(o!!.offerId, port, store.device.name) else null,
        )
        if (pkts.isEmpty()) return
        // Broadcast + direkt an eingetragene und bekannte Geräte (iPhone empfängt ohne Sonderrecht keinen Broadcast)
        val known = (store.peers.values.mapNotNull { it.address } + announced.snapshot().values)
            .map { splitHost(it).first }.filter { parseIp(it) != null }
        val targets = (Discovery.broadcastTargets() + manualAddresses() + known).distinct()
        for (pkt in pkts) for (t in targets) runCatching { u.send(pkt, t, Discovery.UDP_PORT) }
    }

    private fun pruneOnline() {
        val now = nowMs()
        _status.update { s ->
            s.copy(
                online = s.online.filterValues { now - it < 15_000 },
                offers = s.offers.filter { now - it.seen < 10_000 },
                pairingCode = if (offer == null) null else s.pairingCode,
                pairingSecret = if (offer == null) null else s.pairingSecret,
            )
        }
    }

    /** Aufgelöste Adressen der eingetragenen Geräte (dürfen auch außerhalb privater Netze liegen). */
    private fun manualAddresses(): Set<String> {
        val now = nowMs()
        if (now - manualResolvedAt > 60_000) {
            manualResolvedAt = now
            manualAddrs = store.settings.manualPeers.mapNotNull { p -> Net.resolve(splitHost(p).first) }.flatten().toSet()
        }
        return manualAddrs
    }

    /** Darf diese Adresse mit uns sprechen? */
    private fun allowed(host: String): Boolean = Discovery.isLocal(host) || normIp(host) in manualAddresses().map { normIp(it) }

    private fun normIp(h: String) = h.substringBefore('%').removePrefix("::ffff:")

    private fun receiveLoop(u: UdpSocket) {
        val buf = ByteArray(2048)
        while (!u.isClosed) {
            val p = try { u.receive(buf, 1000) ?: continue } catch (_: Exception) { break }
            runCatching { onPacket(p.host, p.length, buf) }
        }
    }

    private fun onPacket(host: String, length: Int, buf: ByteArray) {
        if (host.isEmpty() || !allowed(host)) return
        val disc = vaultKey()?.let { Discovery.discoveryKey(it) }
        val a = Discovery.decode(buf, length, disc) ?: return     // fremder Tresor / gefälscht: verwerfen
        if (a.port !in 1..65535) return
        if (a.pairing) {
            if (a.deviceId == offer?.offerId) return
            val o = PairOffer(a.deviceId, a.name, host, a.port, nowMs())
            _status.update { s -> s.copy(offers = (s.offers.filter { it.deviceId != a.deviceId } + o).takeLast(10)) }
            return
        }
        if (disc == null || a.deviceId == store.device.id) return
        // Wiederholte oder alte Pakete verwerfen (Zeit muss pro Gerät streng steigen)
        val prev = lastAnnounce[a.deviceId] ?: 0L
        if (a.ts <= prev) return
        if (lastAnnounce.size > 256 && prev == 0L) return
        lastAnnounce[a.deviceId] = a.ts
        val now = nowMs()
        announced[a.deviceId] = "$host:${a.port}"
        _status.update { s -> s.copy(online = s.online + (a.deviceId to now)) }
        if (store.peers.containsKey(a.deviceId)) store.updatePeer(a.deviceId) { it.copy(lastSeen = now) }
        if (!store.settings.syncEnabled) return
        val same = Crypto.eq(a.state, Discovery.stateTag(disc, currentState()))
        // Nur das Gerät mit der kleineren ID baut die Verbindung auf (sonst doppelt)
        if (!same && store.device.id < a.deviceId) syncAsync(host, a.port, a.deviceId)
    }

    private fun acceptLoop(s: TcpServer) {
        while (!s.isClosed) {
            val c = try { s.accept() } catch (_: Exception) { if (s.isClosed) break else continue }
            val ip = c.remoteHost
            val now = nowMs()
            if (ip.isEmpty() || !allowed(ip) || (blocked[ip] ?: 0) > now || !connSlots.tryAcquire()) { runCatching { c.close() }; continue }
            if (perIp.compute(ip) { (it ?: 0) + 1 }!! > MAX_CONN_PER_IP) { perIp.compute(ip) { v -> if (v == null || v <= 1) null else v - 1 }; connSlots.release(); runCatching { c.close() }; continue }
            io {
                try {
                    handleIncoming(c)
                } catch (e: Exception) {
                    // Fehlgeschlagener Handshake / fremdes Protokoll: Adresse kurz sperren
                    if (e is SecureChannel.AuthException || e is SecureChannel.ProtocolException || e is kotlinx.serialization.SerializationException) {
                        if (blocked.size > 1024) { val t = nowMs(); blocked.removeIf { _, v -> v < t } }
                        blocked[ip] = nowMs() + BLOCK_MS
                    }
                } finally {
                    runCatching { c.close() }
                    perIp.compute(ip) { v -> if (v == null || v <= 1) null else v - 1 }
                    connSlots.release()
                }
            }
        }
    }

    private fun handleIncoming(c: TcpSocket) {
        c.soTimeout = 10_000
        val f = Framed(c)
        val first = f.recvRaw(SecureChannel.FIRST_MAX)
        if (first.contentEquals(Pairing.MAGIC)) {
            Pairing.serve(f, offer, store.vault) { id, name ->
                offer = null
                store.updatePeer(id) { it.copy(name = name, lastSeen = nowMs()) }
                _status.update { it.copy(pairingCode = null, pairingSecret = null) }
            }
            return
        }
        if (Pairing.isOldProtocol(first) || SecureChannel.isOldProtocol(first)) return   // alte App-Version
        val key = vaultKey() ?: return
        if (!store.settings.syncEnabled) return
        val ch = SecureChannel.handshake(c, key, initiator = false, f = f, first = first)
        session(ch, initiator = false, host = c.remoteHost)
    }

    private fun syncAsync(host: String, port: Int, peerId: String?) {
        val k = peerId ?: "$host:$port"
        if ((backoff[k] ?: 0) > nowMs()) return
        if (!busy.putIfAbsent(k, true)) return
        io {
            try { syncWith(host, port) } catch (e: Exception) {
                backoff[k] = nowMs() + 10_000
                _status.update { it.copy(lastError = describe(e)) }
            } finally { busy.remove(k) }
        }
    }

    private fun syncManual(p: String) {
        val (h, port) = splitHost(p)
        syncAsync(h, port, null)
    }

    /** Sofort mit allen bekannten, erreichbaren Geräten abgleichen. */
    fun syncNow() {
        val now = nowMs()
        backoff.clear()
        for ((id, addr) in announced.snapshot()) {
            if (now - (_status.value.online[id] ?: 0) > 15_000) continue
            val (h, port) = splitHost(addr)
            syncAsync(h, port, id)
        }
        store.settings.manualPeers.forEach { syncManual(it) }
    }

    private fun syncWith(host: String, port: Int) {
        val key = vaultKey() ?: return
        val addr = if (parseIp(host) != null) host else Net.resolve(host).firstOrNull() ?: throw ConnectFailedException("Adresse $host nicht gefunden")
        if (!allowed(addr)) throw NetException("Adresse $host liegt nicht im lokalen Netz")
        tcpConnect(addr, port, 5_000).use { s ->
            val ch = SecureChannel.handshake(s, key, initiator = true)
            session(ch, initiator = true, host = host)
        }
    }

    @Serializable private data class Hello(val deviceId: String, val name: String, val platform: String, val manifest: Map<String, Map<String, Long>>, val proto: Int = 1, val files: List<String> = emptyList())
    @Serializable private data class FileHead(val name: String = "", val done: Boolean = false)
    @Serializable private data class Batch(val items: List<Item> = emptyList(), val done: Boolean = false)

    /** Der eigentliche Abgleich über einen verschlüsselten Kanal. */
    private fun session(ch: SecureChannel, initiator: Boolean, host: String) {
        val myFiles = store.attachmentNames()
        val me = Hello(store.device.id, store.device.name, platform, store.manifest(), PROTO, myFiles.toList())
        val peer: Hello
        if (initiator) { ch.sendText(JsonCfg.encodeToString(me)); peer = JsonCfg.decodeFromString(ch.recvText()) }
        else { peer = JsonCfg.decodeFromString(ch.recvText()); ch.sendText(JsonCfg.encodeToString(me)) }
        if (peer.deviceId == store.device.id || peer.deviceId.length > 64) return
        _status.update { it.copy(syncing = it.syncing + peer.deviceId) }
        try {
            val toSend = store.itemsFor(peer.manifest)
            var received = 0
            var total = 0
            fun sendAll() {
                for (chunk in toSend.chunked(100)) ch.sendText(JsonCfg.encodeToString(Batch(chunk)))
                ch.sendText(JsonCfg.encodeToString(Batch(done = true)))
            }
            fun recvAll() {
                while (true) {
                    val b = JsonCfg.decodeFromString<Batch>(ch.recvText())
                    if (b.items.size > 1000) throw NetException("zu viele Einträge")
                    total += b.items.size
                    if (total > MAX_ITEMS) throw NetException("zu viele Einträge")
                    val ok = b.items.filter { valid(it) }
                    if (ok.isNotEmpty()) received += store.applyRemote(ok)
                    if (b.done) break
                }
            }
            if (initiator) { sendAll(); recvAll() } else { recvAll(); sendAll() }
            // Bilder: nur was der anderen Seite fehlt (Name = Inhalts-Hash, daher keine Konflikte)
            if (peer.proto >= 2) {
                val theirs = peer.files.toHashSet()
                fun sendFiles() {
                    for (n in myFiles) if (n !in theirs) {
                        val bytes = store.attachment(n)?.takeIf { it.length() <= Store.MAX_ATTACHMENT }?.readBytes() ?: continue
                        ch.sendText(JsonCfg.encodeToString(FileHead(n))); ch.send(bytes)
                    }
                    ch.sendText(JsonCfg.encodeToString(FileHead(done = true)))
                }
                fun recvFiles() {
                    var n = 0; var got = 0
                    while (true) {
                        val h = JsonCfg.decodeFromString<FileHead>(ch.recvText())
                        if (h.done) break
                        if (++n > 20_000) throw NetException("zu viele Dateien")
                        if (store.putAttachment(h.name, ch.recv())) got++
                    }
                    if (got > 0) { received += got; store.onChange?.invoke(true) }
                }
                if (initiator) { sendFiles(); recvFiles() } else { recvFiles(); sendFiles() }
            }
            if (received > 0) stateDirty = true
            val now = nowMs()
            store.updatePeer(peer.deviceId) { it.copy(name = peer.name.take(60), platform = peer.platform.take(20), lastSync = now, lastSeen = now, address = if (initiator) "$host:${ch.socket.remotePort}" else it.address) }
            _status.update { it.copy(lastSyncAt = now, lastReceived = received, lastError = null, online = it.online + (peer.deviceId to now)) }
            stateDirty = true
        } finally {
            _status.update { it.copy(syncing = it.syncing - peer.deviceId) }
        }
    }

    // ---------- Kopplung ----------

    /** Dieses Gerät nimmt für 5 Minuten neue Geräte auf; liefert den anzuzeigenden Code. */
    fun startPairing(): String {
        if (store.vault == null) store.setVault(Store.newVault())
        val code = Pairing.newCode()
        val exp = nowMs() + 5 * 60_000
        val o = Pairing.Offer(code, exp)
        offer = o
        _status.update { it.copy(pairingCode = code, pairingExpires = exp, pairingSecret = b64url(o.qrSecret)) }
        scope.launch(ioDispatcher) { announce() }
        return code
    }

    fun stopPairing() { offer = null; _status.update { it.copy(pairingCode = null, pairingSecret = null) } }

    /**
     * Neuen Tresorschlüssel erzeugen (z. B. nach Verlust eines Geräts): alle bisherigen Geräte verlieren
     * den Zugang und müssen neu gekoppelt werden. Notizen bleiben erhalten.
     */
    fun rotateVault() {
        val name = store.vault?.name ?: "Meine Notizen"
        offer = null
        store.setVault(Store.newVault(name))
        store.clearPeers()
        announced.clear(); lastAnnounce.clear(); backoff.clear()
        stateDirty = true
        _status.update { it.copy(online = emptyMap(), pairingCode = null, pairingSecret = null) }
    }

    /** Neues Gerät: mit Code beitreten. Vorhandene Notizen bleiben und werden in den Tresor übernommen. */
    suspend fun join(host: String, port: Int, code: String, qrSecret: ByteArray? = null): Vault = withContext(ioDispatcher) {
        val v = Pairing.join(host, port, code, store.device.id, store.device.name, qrSecret)
        store.setVault(v)
        store.clearPeers()
        stateDirty = true
        backoff.clear()
        runCatching { syncWith(host, port) }.onFailure { e -> _status.update { it.copy(lastError = describe(e)) } }
        onJoined?.invoke()
        v
    }

    private fun describe(e: Throwable): String = when (e) {
        is SecureChannel.AuthException -> "Ein Gerät gehört nicht zu deinem Tresor (ignoriert)"
        is ConnectFailedException -> "Gerät nicht erreichbar"
        is NetTimeoutException -> "Zeitüberschreitung"
        is SecureChannel.ProtocolException -> e.message ?: "Protokollfehler"
        else -> e.message ?: e.toString()
    }

    companion object {
        /** Sitzungsprotokoll: 2 = mit Bildern. */
        const val PROTO = 2
        const val MAX_CONN = 8
        const val MAX_CONN_PER_IP = 2
        const val BLOCK_MS = 30_000L
        const val MAX_ITEMS = 200_000
        private val CTRL = Regex("[\\x00-\\x1f\\x7f]")

        /** Empfangenen Eintrag prüfen (Größen, IDs) – auch Geräte desselben Tresors dürfen nichts Kaputtes einschleusen. */
        fun valid(i: Item): Boolean =
            i.id.length in 1..200 && !CTRL.containsMatchIn(i.id) &&
                (i.parent == null || (i.parent.length in 1..200 && !CTRL.containsMatchIn(i.parent) && i.parent != i.id)) &&
                i.title.length <= 1000 && i.body.length <= 8_000_000 && i.by.length <= 100 &&
                i.vv.size <= 512 && i.vv.all { (k, v) -> k.length <= 100 && v >= 0 } &&
                i.order.isFinite()

        fun splitHost(p: String): Pair<String, Int> {
            val t = p.trim()
            val i = t.lastIndexOf(':')
            return if (i > 0 && t.substring(i + 1).toIntOrNull() != null) t.substring(0, i) to t.substring(i + 1).toInt()
            else t to Discovery.TCP_PORT
        }
    }
}
