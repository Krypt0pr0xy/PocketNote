package app.pocketnote.data

import app.pocketnote.crypto.Crypto

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

val JsonCfg = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

/**
 * Lokaler Speicher, kein Server.
 *
 * Die Notizen liegen lesbar als Markdown in [notesDir] (wie ein Obsidian-Tresor):
 * ```
 * Notizen/
 *   Projekte/                 Notizbuch = Ordner (+ .notizbuch.json mit Farbe/Version)
 *     Gartenhaus.md           Seite = Markdown-Datei mit kurzem Kopf (id, Version …)
 *     Gartenhaus/             Unterseiten von "Gartenhaus"
 *       Materialliste.md
 *   .pocketnote/geloescht.json  gelöschte Einträge (damit der Sync Löschungen verteilt)
 * ```
 * Dateien dürfen auch mit anderen Programmen bearbeitet, angelegt oder gelöscht werden: [rescan] übernimmt das.
 * Gerät, Tresor, Einstellungen und bekannte Geräte liegen in [dir] (App-Konfiguration).
 */
class Store(val dir: File, val notesDir: File = File(dir, "Notizen")) {
    private val items = HashMap<String, Item>()
    private val paths = HashMap<String, File>()      // aktuelle Datei (Seite) bzw. Ordner (Notizbuch)
    private val stamps = HashMap<String, Long>()     // lastModified nach eigenem Schreiben
    private val lock = Any()
    private val metaDir get() = File(notesDir, ".pocketnote")

    /** Wird nach jeder Änderung aufgerufen (lokal oder durch Sync), [remote] = vom Sync. */
    @Volatile var onChange: ((remote: Boolean) -> Unit)? = null

    val device: DeviceInfo
    var settings: Settings = Settings(); private set
    var vault: Vault? = null; private set
    var peers: Map<String, Peer> = emptyMap(); private set

    init {
        dir.mkdirs(); notesDir.mkdirs()
        device = read<DeviceInfo>("device.json") ?: DeviceInfo(UUID.randomUUID().toString(), defaultDeviceName()).also { write("device.json", JsonCfg.encodeToString(it)) }
        settings = read<Settings>("settings.json") ?: Settings()
        vault = read<Vault>("vault.json").also { if (it != null) restrict(File(dir, "vault.json")) }
        peers = (read<List<Peer>>("peers.json") ?: emptyList()).associateBy { it.id }
        synchronized(lock) {
            loadTree()
            migrateJson()
        }
    }

    private inline fun <reified T> read(name: String): T? = runCatching {
        val f = File(dir, name); if (f.exists()) JsonCfg.decodeFromString<T>(f.readText()) else null
    }.getOrNull()

    private fun write(name: String, text: String) = atomicWrite(File(dir, name), text)

    private fun atomicWrite(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "." + f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) { f.writeText(text); tmp.delete() } }
    }

    // ---------- Laden ----------

    private fun loadTree() {
        // Grabsteine
        runCatching { JsonCfg.decodeFromString<List<Item>>(File(metaDir, "geloescht.json").readText()) }.getOrNull()?.forEach { items[it.id] = it }
        notesDir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != ATT_DIR }?.forEach { nbDir ->
            val nb = readNotebook(nbDir) ?: return@forEach
            items[nb.id] = nb; paths[nb.id] = nbDir
            loadPages(nbDir, nb.id)
        }
    }

    private fun loadPages(dir: File, parent: String) {
        dir.listFiles()?.filter { it.isFile && it.name.endsWith(".md") }?.forEach { f ->
            val p = MdFile.read(f, parent) ?: return@forEach
            if (items[p.id]?.deleted == true && compareVv(p.vv, items[p.id]!!.vv) != Order.AFTER) return@forEach
            items[p.id] = p; paths[p.id] = f; stamps[p.id] = f.lastModified()
            val sub = File(dir, f.name.removeSuffix(".md"))
            if (sub.isDirectory) loadPages(sub, p.id)
        }
    }

    private fun readNotebook(d: File): Item? {
        val meta = File(d, NB_META)
        val nb = runCatching { JsonCfg.decodeFromString<Item>(meta.readText()) }.getOrNull() ?: return null
        stamps[nb.id] = meta.lastModified()
        return if (nb.title != d.name && safeName(nb.title) != d.name) nb.copy(title = d.name) else nb
    }

    /** Alte Version (JSON pro Notiz unter items/) einmalig übernehmen. */
    private fun migrateJson() {
        val old = File(dir, "items")
        if (!old.isDirectory) return
        old.listFiles { f -> f.name.endsWith(".json") }?.forEach { f ->
            runCatching { JsonCfg.decodeFromString<Item>(f.readText()) }.getOrNull()?.let { if (items[it.id] == null) items[it.id] = it }
        }
        relayout(); saveTombstones()
        old.renameTo(File(dir, "items-alt-${System.currentTimeMillis()}"))
    }

    // ---------- Abfragen ----------

    fun all(): List<Item> = synchronized(lock) { items.values.toList() }
    fun get(id: String): Item? = synchronized(lock) { items[id] }
    fun visible(): List<Item> = all().filter { !it.deleted }
    fun fileOf(id: String): File? = synchronized(lock) { paths[id] }

    /** Versionsvektoren aller Einträge (für den Abgleich mit einem anderen Gerät). */
    fun manifest(): Map<String, Map<String, Long>> = synchronized(lock) { items.mapValues { it.value.vv } }

    /** Einträge, die das andere Gerät (laut seinem [theirs]) noch nicht oder nur älter hat. */
    fun itemsFor(theirs: Map<String, Map<String, Long>>): List<Item> = synchronized(lock) {
        items.values.filter { mine ->
            val t = theirs[mine.id] ?: return@filter true
            val o = compareVv(mine.vv, t)
            o == Order.AFTER || o == Order.CONCURRENT
        }
    }

    // ---------- Ändern ----------

    private fun bump(i: Item, old: Item?): Item {
        val vv = mergeVv(old?.vv ?: emptyMap(), i.vv)
        val now = System.currentTimeMillis()
        return i.copy(vv = vv + (device.id to ((vv[device.id] ?: 0) + 1)), modified = now, by = device.name, created = if (i.created == 0L) now else i.created)
    }

    /** Lokale Änderung: Zähler dieses Geräts erhöhen. */
    fun save(i: Item): Item {
        val saved = synchronized(lock) {
            val n = bump(i, items[i.id])
            items[n.id] = n
            commit(setOf(n.id))
            n
        }
        onChange?.invoke(false)
        return saved
    }

    /** Mehrere lokale Änderungen auf einmal (z. B. Löschen mit Unterseiten, Import). */
    fun saveAll(list: List<Item>) {
        if (list.isEmpty()) return
        synchronized(lock) {
            for (i in list) items[i.id] = bump(i, items[i.id])
            commit(list.map { it.id }.toSet())
        }
        onChange?.invoke(false)
    }

    /** Einträge eines anderen Geräts übernehmen. Gibt die Zahl der tatsächlich geänderten Einträge zurück. */
    fun applyRemote(remote: List<Item>): Int {
        val changed = mutableSetOf<String>()
        synchronized(lock) {
            for (r in remote) for (i in Merge.merge(items[r.id], r)) { items[i.id] = i; changed += i.id }
            if (changed.isNotEmpty()) commit(changed)
        }
        if (changed.isNotEmpty()) onChange?.invoke(true)
        return changed.size
    }

    /** Dateien nach Änderungen an [ids] auf den Stand bringen. */
    private fun commit(ids: Set<String>) {
        relayout(ids)
        if (ids.any { items[it]?.deleted == true }) saveTombstones()
    }

    private fun saveTombstones() {
        val dead = items.values.filter { it.deleted }.map { it.copy(body = "", title = it.title) }
        atomicWrite(File(metaDir, "geloescht.json"), JsonCfg.encodeToString(dead))
    }

    // ---------- Dateien anordnen ----------

    private fun liveChildren(parent: String?) = items.values.filter { !it.deleted && it.parent == parent && (parent != null || it.kind == Kind.NOTEBOOK) }
        .sortedWith(compareBy<Item>({ it.created }, { it.id }))

    /** Gewünschter Ort jedes lebenden Eintrags (Ordnername = Titel, eindeutig unter Geschwistern). */
    private fun desiredPaths(): Map<String, File> {
        val out = HashMap<String, File>()
        fun place(list: List<Item>, base: File, isNb: Boolean) {
            val used = HashSet<String>()
            for (i in list) {
                val stem = safeName(i.title.ifBlank { if (isNb) "Notizbuch" else "Ohne Titel" }).let { if (isNb && it.equals(ATT_DIR, true)) "${it}_" else it }
                var name = stem; var n = 2
                while (!used.add(name.lowercase())) name = "$stem (${n++})"
                val f = if (isNb) File(base, name) else File(base, "$name.md")
                out[i.id] = f
                val childBase = if (isNb) f else File(base, name)
                val kids = items.values.filter { !it.deleted && it.kind == Kind.PAGE && it.parent == i.id }.sortedWith(compareBy<Item>({ it.created }, { it.id }))
                if (kids.isNotEmpty()) place(kids, childBase, false)
            }
        }
        place(items.values.filter { !it.deleted && it.kind == Kind.NOTEBOOK }.sortedWith(compareBy<Item>({ it.created }, { it.id })), notesDir, true)
        // Seiten ohne gültiges Notizbuch (z. B. Elternteil noch nicht synchronisiert): in "Unsortiert"
        val orphans = items.values.filter { !it.deleted && it.kind == Kind.PAGE && it.id !in out }
        if (orphans.isNotEmpty()) place(orphans.filter { o -> orphans.none { it.id == o.parent } }, File(notesDir, ".unsortiert"), false)
        return out
    }

    private fun depth(i: Item): Int { var d = 0; var c = i; while (d < 20) { c = items[c.parent ?: break] ?: break; d++ }; return d }

    /** Verschiebt/schreibt Dateien, damit sie zum Datenstand passen. [dirty] = Inhalt neu schreiben. */
    private fun relayout(dirty: Set<String>? = null) {
        val want = desiredPaths()
        // gelöschte Einträge: Datei entfernen
        for ((id, f) in paths.toMap()) if (items[id]?.deleted != false || id !in want) {
            val it = items[id]
            if (it?.kind == Kind.NOTEBOOK) { File(f, NB_META).delete(); deleteIfEmptyTree(f) } else { f.delete(); deleteIfEmptyTree(File(f.parentFile, f.name.removeSuffix(".md"))) }
            paths.remove(id); stamps.remove(id)
        }
        for (i in want.keys.mapNotNull { items[it] }.sortedBy { depth(it) }) {
            val target = want[i.id]!!
            val cur = paths[i.id]
            if (cur != null && cur.path != target.path) {
                if (i.kind == Kind.NOTEBOOK) {
                    if (cur.isDirectory && !target.exists()) { cur.renameTo(target); movePrefix(cur, target) }
                } else {
                    val oldDir = File(cur.parentFile, cur.name.removeSuffix(".md"))
                    val newDir = File(target.parentFile, target.name.removeSuffix(".md"))
                    target.parentFile.mkdirs()
                    if (oldDir.isDirectory && !newDir.exists()) { oldDir.renameTo(newDir); movePrefix(oldDir, newDir) }
                    if (cur.exists() && !target.exists()) cur.renameTo(target) else cur.delete()
                    deleteIfEmptyTree(cur.parentFile.takeIf { it != notesDir })
                }
            }
            val moved = cur == null || cur.path != target.path
            if (moved || dirty == null || i.id in dirty) {
                paths[i.id] = target
                if (i.kind == Kind.NOTEBOOK) {
                    target.mkdirs()
                    val meta = File(target, NB_META)
                    atomicWrite(meta, JsonCfg.encodeToString(i.copy(body = "")))
                    stamps[i.id] = meta.lastModified()
                } else {
                    atomicWrite(target, MdFile.render(i))
                    stamps[i.id] = target.lastModified()
                }
            }
        }
    }

    private fun movePrefix(from: File, to: File) {
        val p = from.path + File.separator
        for ((id, f) in paths.toMap()) if (f.path.startsWith(p)) paths[id] = File(to.path + File.separator + f.path.removePrefix(p))
    }

    private fun deleteIfEmptyTree(d: File?) {
        if (d == null || !d.isDirectory || d == notesDir) return
        d.listFiles()?.filter { it.isDirectory }?.forEach { deleteIfEmptyTree(it) }
        if (d.listFiles()?.isEmpty() == true) d.delete()
    }

    // ---------- Änderungen von aussen ----------

    /**
     * Übernimmt Änderungen, die mit anderen Programmen an den Dateien gemacht wurden
     * (bearbeitet, neu angelegt, gelöscht). Gibt die Zahl der Änderungen zurück.
     */
    fun rescan(): Int {
        val changes = mutableListOf<Item>()
        synchronized(lock) {
            val seen = HashSet<String>()
            val dirs = notesDir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != ATT_DIR }.orEmpty()
            for (d in dirs) {
                val meta = File(d, NB_META)
                var nb = if (meta.exists()) runCatching { JsonCfg.decodeFromString<Item>(meta.readText()) }.getOrNull() else null
                if (nb == null || items[nb.id]?.deleted == true) {
                    // neuer Ordner: neues Notizbuch
                    nb = Item(UUID.randomUUID().toString(), Kind.NOTEBOOK, title = d.name)
                    changes += nb; paths[nb.id] = d
                } else {
                    val known = items[nb.id]
                    if (known != null && paths[nb.id]?.path != d.path && !d.name.equals(safeName(known.title), true)) {
                        changes += known.copy(title = d.name); paths[nb.id] = d     // Ordner umbenannt
                    } else if (known == null) { changes += nb; paths[nb.id] = d }
                }
                seen += nb.id
                scanPages(d, nb.id, seen, changes)
            }
            // verschwundene Dateien = gelöscht
            for (i in items.values.toList()) if (!i.deleted && i.id !in seen && paths[i.id] != null && !paths[i.id]!!.exists()) {
                changes += i.copy(deleted = true, body = "")
            }
            if (changes.isEmpty()) return 0
            for (c in changes) items[c.id] = bump(c, items[c.id])
            commit(changes.map { it.id }.toSet())
        }
        onChange?.invoke(false)
        return changes.size
    }

    private fun scanPages(dir: File, parent: String, seen: MutableSet<String>, changes: MutableList<Item>) {
        val files = dir.listFiles().orEmpty()
        val mdStems = files.filter { it.isFile && it.name.endsWith(".md") }.map { it.name.removeSuffix(".md") }.toSet()
        for (f in files.filter { it.isFile && it.name.endsWith(".md") && !it.name.startsWith(".") }) {
            val known = MdFile.peekId(f)?.let { items[it] }
            val id: String
            if (known == null || known.deleted && f.lastModified() == stamps[known.id]) {
                // neue Datei von aussen
                val p = MdFile.read(f, parent) ?: continue
                val n = if (p.id.isBlank() || items[p.id] != null) p.copy(id = UUID.randomUUID().toString()) else p
                changes += n.copy(parent = parent, vv = emptyMap()); paths[n.id] = f; id = n.id
            } else {
                id = known.id
                if (f.lastModified() != stamps[id] || paths[id]?.path != f.path) {
                    val p = MdFile.read(f, parent)
                    if (p != null) {
                        val fileTitle = f.name.removeSuffix(".md")
                        val title = if (safeName(p.title).equals(fileTitle, true) || p.title == fileTitle) p.title else fileTitle
                        if (p.body != known.body || title != known.title || known.parent != parent || known.deleted) {
                            changes += known.copy(body = p.body, title = title, parent = parent, deleted = false)
                        }
                    }
                    paths[id] = f; stamps[id] = f.lastModified()
                }
            }
            seen += id
            val sub = File(dir, f.name.removeSuffix(".md"))
            if (sub.isDirectory) scanPages(sub, id, seen, changes)
        }
        // Unterordner ohne passende .md-Datei: als Seite übernehmen
        for (d in files.filter { it.isDirectory && !it.name.startsWith(".") && it.name !in mdStems }) {
            val p = Item(UUID.randomUUID().toString(), Kind.PAGE, parent = parent, title = d.name)
            changes += p; seen += p.id
            scanPages(d, p.id, seen, changes)
        }
    }

    // ---------- Bilder (Anhänge) ----------
    /** Bilder liegen lesbar im Notizordner unter "Anhänge", Name = Inhalts-Hash (gleich auf allen Geräten). */
    val attachDir get() = File(notesDir, ATT_DIR)

    fun attachmentNames(): Set<String> = attachDir.listFiles()?.filter { it.isFile && ATT_NAME.matches(it.name) }?.map { it.name }?.toSet().orEmpty()

    /** Bild zu einem Verweis (Name, "Anhänge/name", relativer Pfad) finden. */
    fun attachment(ref: String): File? {
        val n = runCatching { java.net.URLDecoder.decode(ref.replace("+", "%2B"), "UTF-8") }.getOrDefault(ref).substringAfterLast('/').substringAfterLast('\\').trim()
        if (n.isEmpty() || n.startsWith(".")) return null
        return File(attachDir, n).takeIf { it.isFile }
    }

    /** Bild speichern; gibt den Dateinamen zurück. null = kein unterstütztes Bildformat. */
    fun addAttachment(bytes: ByteArray): String? {
        val ext = imageExt(bytes) ?: return null
        val name = "bild-" + Crypto.sha256(bytes).take(8).joinToString("") { "%02x".format(it) } + "." + ext
        val f = File(attachDir, name)
        if (!f.exists()) { attachDir.mkdirs(); val tmp = File(attachDir, ".$name.tmp"); tmp.writeBytes(bytes); if (!tmp.renameTo(f)) { f.writeBytes(bytes); tmp.delete() } }
        onChange?.invoke(false)
        return name
    }

    /** Bild von einem anderen Gerät übernehmen (Name muss zum Inhalt passen). */
    fun putAttachment(name: String, bytes: ByteArray): Boolean {
        if (!ATT_NAME.matches(name) || bytes.size > MAX_ATTACHMENT) return false
        val ext = imageExt(bytes) ?: return false
        val expect = "bild-" + Crypto.sha256(bytes).take(8).joinToString("") { "%02x".format(it) } + "." + ext
        if (expect != name) return false
        val f = File(attachDir, name)
        if (f.exists()) return false
        attachDir.mkdirs()
        val tmp = File(attachDir, ".$name.tmp"); tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) { tmp.delete(); return false }
        return true
    }

    // ---------- Einstellungen, Tresor, Geräte ----------

    fun updateSettings(s: Settings) { settings = s; write("settings.json", JsonCfg.encodeToString(s)) }

    fun setVault(v: Vault?) {
        vault = v
        if (v == null) File(dir, "vault.json").delete() else { write("vault.json", JsonCfg.encodeToString(v)); restrict(File(dir, "vault.json")) }
    }

    /** Datei nur für den eigenen Benutzer lesbar (Tresorschlüssel). */
    private fun restrict(f: File) {
        runCatching {
            java.nio.file.Files.setPosixFilePermissions(f.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))
        }.onFailure {
            f.setReadable(false, false); f.setReadable(true, true); f.setWritable(false, false); f.setWritable(true, true)
        }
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
        const val NB_META = ".notizbuch.json"
        const val ATT_DIR = "Anhänge"
        const val MAX_ATTACHMENT = 25 * 1024 * 1024
        val ATT_NAME = Regex("^bild-[0-9a-f]{16}\\.(png|jpg|gif|webp)$")

        /** Bildformat an den ersten Bytes erkennen. */
        fun imageExt(b: ByteArray): String? = when {
            b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() -> "png"
            b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte() -> "jpg"
            b.size > 6 && String(b, 0, 4, Charsets.ISO_8859_1) == "GIF8" -> "gif"
            b.size > 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "webp"
            else -> null
        }

        fun newVault(name: String = "Meine Notizen"): Vault {
            val k = ByteArray(32).also { SecureRandom().nextBytes(it) }
            return Vault(Base64.getEncoder().encodeToString(k), name, System.currentTimeMillis())
        }

        /** Titel als Datei-/Ordnername (gültig auf Windows, Linux und Android). */
        fun safeName(t: String): String {
            var s = t.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_").trim().trimEnd('.').take(80)
            if (s.isEmpty() || s.startsWith(".")) s = "_" + s
            if (s.uppercase().substringBefore('.') in setOf("CON", "PRN", "AUX", "NUL", "COM1", "COM2", "LPT1", "LPT2")) s = "_$s"
            return s
        }

        fun defaultDeviceName(): String = runCatching {
            System.getProperty("pocketnote.deviceName")
                ?: java.net.InetAddress.getLocalHost().hostName.takeIf { it.isNotBlank() && it != "localhost" }
        }.getOrNull() ?: "Gerät"

        fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
    }
}

/** Seite als lesbare Markdown-Datei mit kurzem Kopf (Front Matter). */
object MdFile {
    fun render(i: Item): String = buildString {
        append("---\n")
        append("id: ").append(i.id).append('\n')
        append("titel: ").append(i.title.replace('\n', ' ')).append('\n')
        append("erstellt: ").append(iso(i.created)).append('\n')
        append("geaendert: ").append(iso(i.modified)).append('\n')
        if (i.by.isNotEmpty()) append("geraet: ").append(i.by.replace('\n', ' ')).append('\n')
        if (i.pinned) append("angeheftet: true\n")
        append("reihenfolge: ").append(i.order).append('\n')
        append("version: ").append(i.vv.entries.sortedBy { it.key }.joinToString(", ") { "${it.key}=${it.value}" }).append('\n')
        append("---\n")
        append(i.body)
        if (!i.body.endsWith("\n")) append('\n')
    }

    private fun iso(t: Long) = java.time.Instant.ofEpochMilli(t).toString()
    private fun parseTime(s: String?) = runCatching { java.time.Instant.parse(s!!.trim()).toEpochMilli() }.getOrDefault(0L)

    fun peekId(f: File): String? = runCatching {
        f.bufferedReader().use { r ->
            if (r.readLine()?.trim() != "---") return null
            repeat(20) { val l = r.readLine() ?: return null; if (l.trim() == "---") return null; if (l.startsWith("id:")) return l.removePrefix("id:").trim() }
            null
        }
    }.getOrNull()

    /** Liest eine Seite. Dateien ohne PocketNote-Kopf werden als neue Seite gelesen (id leer). */
    fun read(f: File, parent: String): Item? = runCatching {
        val text = f.readText().replace("\r\n", "\n")
        val title0 = f.name.removeSuffix(".md")
        val (head, body) = split(text)
        val m = head.orEmpty()
        if (m["id"].isNullOrBlank()) {
            // fremdes Markdown: Kopf (falls vorhanden) bleibt Teil des Texts
            return Item("", Kind.PAGE, parent = parent, title = title0, body = text.trimEnd('\n'), created = f.lastModified())
        }
        Item(
            id = m["id"]!!, kind = Kind.PAGE, parent = parent,
            title = m["titel"]?.takeIf { it.isNotBlank() } ?: title0,
            body = body.removeSuffix("\n"),
            pinned = m["angeheftet"] == "true",
            order = m["reihenfolge"]?.toDoubleOrNull() ?: 0.0,
            created = parseTime(m["erstellt"]), modified = parseTime(m["geaendert"]),
            by = m["geraet"] ?: "",
            vv = m["version"].orEmpty().split(',').mapNotNull { e -> e.split('=').takeIf { it.size == 2 }?.let { it[0].trim() to (it[1].trim().toLongOrNull() ?: 0) } }.toMap(),
        )
    }.getOrNull()

    private fun split(text: String): Pair<Map<String, String>?, String> {
        if (!text.startsWith("---\n")) return null to text
        val end = text.indexOf("\n---\n", 3)
        if (end < 0) return null to text
        val head = text.substring(4, end).lines().mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim() to l.substring(it + 1).trim() } }.toMap()
        return head to text.substring(end + 5)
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
