package app.pocketnote.sync

import app.pocketnote.crypto.Crypto
import app.pocketnote.data.Item
import app.pocketnote.data.JsonCfg
import app.pocketnote.data.Store
import app.pocketnote.data.Vault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Gerät im Kopplungsmodus, gefunden im Netz. */
data class PairOffer(val deviceId: String, val name: String, val host: String, val port: Int, val seen: Long)

data class SyncStatus(
    val running: Boolean = false,
    /** Gerät-ID -> Zeitpunkt der letzten Ankündigung (nur Geräte derselben Person). */
    val online: Map<String, Long> = emptyMap(),
    val syncing: Set<String> = emptySet(),
    val lastError: String? = null,
    val pairingCode: String? = null,
    val pairingExpires: Long = 0,
    val offers: List<PairOffer> = emptyList(),
    val tcpPort: Int = 0,
    val lastSyncAt: Long = 0,
    val lastReceived: Int = 0,
)

/**
 * Peer-to-peer-Synchronisation im lokalen Netz, ohne Server.
 * 1. Jedes Gerät kündigt sich alle paar Sekunden per UDP-Broadcast an (HMAC mit Tresorschlüssel).
 * 2. Erkennt ein Gerät eine gültige Ankündigung eines eigenen Geräts mit anderem Notizenstand,
 *    baut es eine TCP-Verbindung auf: Handshake ([SecureChannel]) + verschlüsselter Abgleich.
 * 3. Abgleich über Versionsvektoren: jede Seite schickt nur, was der anderen fehlt.
 * Geräte anderer Personen (anderer Tresor) werden ignoriert: ihre Ankündigungen lassen sich nicht prüfen
 * und ihr Handshake scheitert.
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

    private var udp: DatagramSocket? = null
    private var server: ServerSocket? = null
    private var jobs = mutableListOf<Job>()
    private val io = Executors.newCachedThreadPool { r -> Thread(r, "pocketnote-sync").apply { isDaemon = true } }
    private val busy = ConcurrentHashMap.newKeySet<String>()
    private val backoff = ConcurrentHashMap<String, Long>()
    @Volatile private var offer: Pairing.Offer? = null
    @Volatile private var stateHash: ByteArray = ByteArray(32)
    @Volatile private var stateDirty = true

    /** Nach dem Beitritt: mit diesem Gerät sofort abgleichen. */
    var onJoined: (() -> Unit)? = null

    private fun vaultKey(): ByteArray? = store.vault?.let { Base64.getDecoder().decode(it.key) }

    fun start() {
        if (_status.value.running) return
        onStart()
        _status.update { it.copy(running = true, lastError = null) }
        val ss = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(Discovery.TCP_PORT)) } }
            .recoverCatching { ServerSocket(0) }.getOrNull()
        server = ss
        _status.update { it.copy(tcpPort = ss?.localPort ?: 0) }
        udp = runCatching {
            DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(InetSocketAddress(Discovery.UDP_PORT)); soTimeout = 1000 }
        }.getOrElse { e -> _status.update { it.copy(lastError = "UDP: ${e.message}") }; null }

        ss?.let { s -> io.execute { acceptLoop(s) } }
        udp?.let { u -> io.execute { receiveLoop(u) } }
        jobs += scope.launch(Dispatchers.IO) {
            while (isActive) {
                announce()
                pruneOnline()
                delay(3000)
            }
        }
        jobs += scope.launch(Dispatchers.IO) {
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
        scope.launch(Dispatchers.IO) { announce() }
    }

    private fun currentState(): ByteArray {
        if (stateDirty) {
            stateDirty = false
            val m = store.manifest().toSortedMap()
            val sb = StringBuilder()
            for ((id, vv) in m) { sb.append(id).append('='); vv.toSortedMap().forEach { (k, v) -> sb.append(k).append(':').append(v).append(',') }; sb.append(';') }
            stateHash = Crypto.sha256(sb.toString().toByteArray())
        }
        return stateHash
    }

    private fun announce() {
        val u = udp ?: return
        val key = vaultKey()
        val disc = key?.let { Discovery.discoveryKey(it) }
        val o = offer
        val pairing = o != null && System.currentTimeMillis() < o.expires && o.failures < 3
        if (o != null && !pairing) { offer = null; _status.update { it.copy(pairingCode = null) } }
        if (disc == null && !pairing) return
        val pkt = Discovery.encode(store.device.id, server?.localPort ?: 0, disc, pairing, store.device.name, currentState())
        for (t in Discovery.broadcastTargets()) runCatching { u.send(DatagramPacket(pkt, pkt.size, t, Discovery.UDP_PORT)) }
        for (p in store.settings.manualPeers) runCatching {
            val (h, _) = splitHost(p)
            u.send(DatagramPacket(pkt, pkt.size, InetAddress.getByName(h), Discovery.UDP_PORT))
        }
    }

    private fun pruneOnline() {
        val now = System.currentTimeMillis()
        _status.update { s ->
            s.copy(
                online = s.online.filterValues { now - it < 15_000 },
                offers = s.offers.filter { now - it.seen < 10_000 },
                pairingCode = if (offer == null) null else s.pairingCode,
            )
        }
    }

    private fun receiveLoop(u: DatagramSocket) {
        val buf = ByteArray(2048)
        while (!u.isClosed) {
            val p = DatagramPacket(buf, buf.size)
            try { u.receive(p) } catch (_: SocketTimeoutException) { continue } catch (_: Exception) { break }
            val a = Discovery.decode(buf, p.length) ?: continue
            if (a.deviceId == store.device.id) continue
            val host = p.address.hostAddress ?: continue
            if (a.pairing && a.name.isNotEmpty()) {
                val o = PairOffer(a.deviceId, a.name, host, a.port, System.currentTimeMillis())
                _status.update { s -> s.copy(offers = s.offers.filter { it.deviceId != a.deviceId } + o) }
            }
            val key = vaultKey() ?: continue
            val disc = Discovery.discoveryKey(key)
            if (!Discovery.verify(a, disc)) continue          // fremdes Gerät oder andere Person: ignorieren
            val now = System.currentTimeMillis()
            _status.update { s -> s.copy(online = s.online + (a.deviceId to now)) }
            store.updatePeer(a.deviceId) { it.copy(lastSeen = now, address = "$host:${a.port}") }
            if (!store.settings.syncEnabled) continue
            val same = Crypto.eq(a.state, Discovery.stateTag(disc, currentState()))
            // Nur das Gerät mit der kleineren ID baut die Verbindung auf (sonst doppelt)
            if (!same && store.device.id < a.deviceId) syncAsync(host, a.port, a.deviceId)
        }
    }

    private fun acceptLoop(s: ServerSocket) {
        while (!s.isClosed) {
            val c = try { s.accept() } catch (_: Exception) { break }
            io.execute { runCatching { handleIncoming(c) }.onFailure { e -> if (e is SecureChannel.AuthException) Unit }; runCatching { c.close() } }
        }
    }

    private fun handleIncoming(c: Socket) {
        c.soTimeout = 15_000
        val f = Framed(c)
        val first = f.recvRaw(256)
        if (first.contentEquals(Pairing.MAGIC)) {
            Pairing.serve(f, offer, store.vault) { id, name ->
                offer = null
                store.updatePeer(id) { it.copy(name = name, lastSeen = System.currentTimeMillis()) }
                _status.update { it.copy(pairingCode = null) }
            }
            return
        }
        val key = vaultKey() ?: return
        if (!store.settings.syncEnabled) return
        val ch = SecureChannel.handshake(c, key, initiator = false, f = f, first = first)
        session(ch, initiator = false, host = c.inetAddress.hostAddress ?: "")
    }

    private fun syncAsync(host: String, port: Int, peerId: String?) {
        val k = peerId ?: "$host:$port"
        if ((backoff[k] ?: 0) > System.currentTimeMillis()) return
        if (!busy.add(k)) return
        io.execute {
            try { syncWith(host, port) } catch (e: Exception) {
                backoff[k] = System.currentTimeMillis() + 10_000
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
        val now = System.currentTimeMillis()
        backoff.clear()
        for (peer in store.peers.values) {
            if (now - (_status.value.online[peer.id] ?: 0) > 15_000 || peer.address.isEmpty()) continue
            val (h, port) = splitHost(peer.address)
            syncAsync(h, port, peer.id)
        }
        store.settings.manualPeers.forEach { syncManual(it) }
    }

    private fun syncWith(host: String, port: Int) {
        val key = vaultKey() ?: return
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 5_000)
            val ch = SecureChannel.handshake(s, key, initiator = true)
            session(ch, initiator = true, host = host)
        }
    }

    @Serializable private data class Hello(val deviceId: String, val name: String, val platform: String, val manifest: Map<String, Map<String, Long>>)
    @Serializable private data class Batch(val items: List<Item> = emptyList(), val done: Boolean = false)

    /** Der eigentliche Abgleich über einen verschlüsselten Kanal. */
    private fun session(ch: SecureChannel, initiator: Boolean, host: String) {
        val me = Hello(store.device.id, store.device.name, platform, store.manifest())
        val peer: Hello
        if (initiator) { ch.sendText(JsonCfg.encodeToString(me)); peer = JsonCfg.decodeFromString(ch.recvText()) }
        else { peer = JsonCfg.decodeFromString(ch.recvText()); ch.sendText(JsonCfg.encodeToString(me)) }
        if (peer.deviceId == store.device.id) return
        _status.update { it.copy(syncing = it.syncing + peer.deviceId) }
        try {
            val toSend = store.itemsFor(peer.manifest)
            var received = 0
            fun sendAll() {
                for (chunk in toSend.chunked(100)) ch.sendText(JsonCfg.encodeToString(Batch(chunk)))
                ch.sendText(JsonCfg.encodeToString(Batch(done = true)))
            }
            fun recvAll() {
                while (true) {
                    val b = JsonCfg.decodeFromString<Batch>(ch.recvText())
                    if (b.items.isNotEmpty()) received += store.applyRemote(b.items)
                    if (b.done) break
                }
            }
            if (initiator) { sendAll(); recvAll() } else { recvAll(); sendAll() }
            if (received > 0) stateDirty = true
            val now = System.currentTimeMillis()
            store.updatePeer(peer.deviceId) { it.copy(name = peer.name, platform = peer.platform, lastSync = now, lastSeen = now, address = if (initiator) "$host:${ch.socket.port}" else it.address) }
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
        val exp = System.currentTimeMillis() + 5 * 60_000
        offer = Pairing.Offer(code, exp)
        _status.update { it.copy(pairingCode = code, pairingExpires = exp) }
        scope.launch(Dispatchers.IO) { announce() }
        return code
    }

    fun stopPairing() { offer = null; _status.update { it.copy(pairingCode = null) } }

    /** Neues Gerät: mit Code beitreten. Vorhandene Notizen bleiben und werden in den Tresor übernommen. */
    suspend fun join(host: String, port: Int, code: String): Vault = withContext(Dispatchers.IO) {
        val v = Pairing.join(host, port, code, store.device.id, store.device.name)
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
        is java.net.ConnectException -> "Gerät nicht erreichbar"
        is SocketTimeoutException -> "Zeitüberschreitung"
        else -> e.message ?: e.toString()
    }

    companion object {
        fun splitHost(p: String): Pair<String, Int> {
            val t = p.trim()
            val i = t.lastIndexOf(':')
            return if (i > 0 && t.substring(i + 1).toIntOrNull() != null) t.substring(0, i) to t.substring(i + 1).toInt()
            else t to Discovery.TCP_PORT
        }
    }
}
