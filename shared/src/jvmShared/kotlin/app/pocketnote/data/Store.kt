package app.pocketnote.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

val JsonCfg = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

/**
 * Alles liegt lokal in [dir] (kein Server): eine JSON-Datei pro Notiz unter items/, dazu
 * Gerät, Tresor, Einstellungen und bekannte Geräte. Thread-sicher (UI und Sync greifen parallel zu).
 */
class Store(val dir: File) {
    private val itemsDir = File(dir, "items").apply { mkdirs() }
    private val items = HashMap<String, Item>()
    private val lock = Any()

    /** Wird nach jeder Änderung aufgerufen (lokal oder durch Sync), [remote] = vom Sync. */
    @Volatile var onChange: ((remote: Boolean) -> Unit)? = null

    val device: DeviceInfo
    var settings: Settings = Settings(); private set
    var vault: Vault? = null; private set
    var peers: Map<String, Peer> = emptyMap(); private set

    init {
        dir.mkdirs()
        device = read<DeviceInfo>("device.json") ?: DeviceInfo(UUID.randomUUID().toString(), defaultDeviceName()).also { write("device.json", JsonCfg.encodeToString(it)) }
        settings = read<Settings>("settings.json") ?: Settings()
        vault = read<Vault>("vault.json")
        peers = (read<List<Peer>>("peers.json") ?: emptyList()).associateBy { it.id }
        itemsDir.listFiles { f -> f.name.endsWith(".json") }?.forEach { f ->
            runCatching { JsonCfg.decodeFromString<Item>(f.readText()) }.getOrNull()?.let { items[it.id] = it }
        }
    }

    private inline fun <reified T> read(name: String): T? = runCatching {
        val f = File(dir, name); if (f.exists()) JsonCfg.decodeFromString<T>(f.readText()) else null
    }.getOrNull()

    private fun write(name: String, text: String) = atomicWrite(File(dir, name), text)

    private fun atomicWrite(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    // ---------- Notizen ----------

    fun all(): List<Item> = synchronized(lock) { items.values.toList() }
    fun get(id: String): Item? = synchronized(lock) { items[id] }
    fun visible(): List<Item> = all().filter { !it.deleted }

    /** Versionsvektoren aller Einträge (für den Abgleich mit einem anderen Gerät). */
    fun manifest(): Map<String, Map<String, Long>> = synchronized(lock) { items.mapValues { it.value.vv } }

    private fun persist(i: Item) {
        items[i.id] = i
        atomicWrite(File(itemsDir, safeName(i.id) + ".json"), JsonCfg.encodeToString(i))
    }

    /** Lokale Änderung: Zähler dieses Geräts erhöhen. */
    fun save(i: Item): Item {
        val saved = synchronized(lock) {
            val old = items[i.id]
            val vv = mergeVv(old?.vv ?: emptyMap(), i.vv)
            val now = System.currentTimeMillis()
            val n = i.copy(
                vv = vv + (device.id to ((vv[device.id] ?: 0) + 1)),
                modified = now, by = device.name, created = if (i.created == 0L) now else i.created,
            )
            persist(n); n
        }
        onChange?.invoke(false)
        return saved
    }

    /** Einträge eines anderen Geräts übernehmen. Gibt die Zahl der tatsächlich geänderten Einträge zurück. */
    fun applyRemote(remote: List<Item>): Int {
        var changed = 0
        synchronized(lock) {
            for (r in remote) {
                val out = Merge.merge(items[r.id], r)
                for (i in out) { persist(i); changed++ }
            }
        }
        if (changed > 0) onChange?.invoke(true)
        return changed
    }

    /** Einträge, die das andere Gerät (laut seinem [manifest]) noch nicht oder nur älter hat. */
    fun itemsFor(theirs: Map<String, Map<String, Long>>): List<Item> = synchronized(lock) {
        items.values.filter { mine ->
            val t = theirs[mine.id] ?: return@filter true
            val o = compareVv(mine.vv, t)
            o == Order.AFTER || o == Order.CONCURRENT
        }
    }

    // ---------- Einstellungen, Tresor, Geräte ----------

    fun updateSettings(s: Settings) { settings = s; write("settings.json", JsonCfg.encodeToString(s)) }

    fun setVault(v: Vault?) {
        vault = v
        if (v == null) File(dir, "vault.json").delete() else write("vault.json", JsonCfg.encodeToString(v))
    }

    fun setDeviceName(name: String): DeviceInfo {
        val d = device.copy(name = name.trim().ifEmpty { device.name })
        write("device.json", JsonCfg.encodeToString(d))
        return d
    }

    fun updatePeer(id: String, f: (Peer) -> Peer) = synchronized(lock) {
        peers = peers + (id to f(peers[id] ?: Peer(id)))
        write("peers.json", JsonCfg.encodeToString(peers.values.toList()))
    }

    fun removePeer(id: String) = synchronized(lock) {
        peers = peers - id
        write("peers.json", JsonCfg.encodeToString(peers.values.toList()))
    }

    fun clearPeers() = synchronized(lock) { peers = emptyMap(); File(dir, "peers.json").delete() }

    companion object {
        fun newVault(name: String = "Meine Notizen"): Vault {
            val k = ByteArray(32).also { SecureRandom().nextBytes(it) }
            return Vault(Base64.getEncoder().encodeToString(k), name, System.currentTimeMillis())
        }

        fun safeName(id: String) = id.replace(Regex("[^A-Za-z0-9_.-]"), "_")

        fun defaultDeviceName(): String = runCatching {
            System.getProperty("pocketnote.deviceName")
                ?: java.net.InetAddress.getLocalHost().hostName.takeIf { it.isNotBlank() && it != "localhost" }
        }.getOrNull() ?: "Gerät"

        fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
    }
}

/** Zusammenführen einer lokalen und einer entfernten Fassung (auf beiden Geräten mit demselben Ergebnis). */
object Merge {
    /** Liefert die zu speichernden Einträge (leer = nichts zu tun). */
    fun merge(local: Item?, remote: Item): List<Item> {
        if (local == null) return listOf(remote)
        return when (compareVv(remote.vv, local.vv)) {
            Order.AFTER -> listOf(remote)
            Order.BEFORE, Order.EQUAL -> emptyList()
            Order.CONCURRENT -> {
                val (win, lose) = pick(local, remote)
                val merged = win.copy(vv = mergeVv(local.vv, remote.vv))
                val out = mutableListOf(merged)
                // gelöscht gegen bearbeitet: die bearbeitete Fassung gewinnt (pick), keine Kopie nötig
                if (lose.kind == Kind.PAGE && !lose.deleted && !win.deleted && (lose.body != win.body || lose.title != win.title)) {
                    out += conflictCopy(lose)
                }
                out
            }
        }
    }

    /** Nicht gelöscht vor gelöscht, dann die jüngere Änderung, sonst stabil nach Inhalt. */
    fun pick(a: Item, b: Item): Pair<Item, Item> {
        val ka = key(a); val kb = key(b)
        return if (compareKeys(ka, kb) >= 0) a to b else b to a
    }

    private fun key(i: Item) = Triple(if (i.deleted) 0 else 1, i.modified, Store.sha(i.title + "\u0000" + i.body + i.vv.toSortedMap()))
    private fun compareKeys(a: Triple<Int, Long, String>, b: Triple<Int, Long, String>): Int =
        compareValuesBy(a, b, { it.first }, { it.second }, { it.third })

    fun conflictCopy(lose: Item): Item = lose.copy(
        id = lose.id + "~" + Store.sha(lose.vv.toSortedMap().toString() + lose.body),
        title = lose.title.ifBlank { "Ohne Titel" } + " (Konflikt ${lose.by})",
        vv = mapOf("konflikt" to 1L),
    )
}
