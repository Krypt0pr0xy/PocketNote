package app.pocketnote

import app.pocketnote.platform.ioDispatcher
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.pocketnote.data.Item
import app.pocketnote.data.Kind
import app.pocketnote.data.Settings
import app.pocketnote.data.Store
import app.pocketnote.data.Vault
import app.pocketnote.sync.SyncService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.pocketnote.platform.File
import app.pocketnote.platform.b64
import app.pocketnote.platform.newUuid
import app.pocketnote.platform.nowMs

enum class Tab(val label: String) { NOTES("Notizen"), SEARCH("Suche"), SYNC("Sync"), SETTINGS("Einstellungen") }

/** Zustand der Oberfläche, gemeinsam für Android und PC. */
class AppState(
    val store: Store,
    val scope: CoroutineScope,
    val platform: String,
    /** Zielordner für den Markdown-Export. */
    val exportDir: File,
    /** PC: Ordner regelmässig auf Änderungen von aussen prüfen (z. B. Obsidian, Texteditor). */
    private val watchFiles: Boolean = false,
    onNetStart: () -> Unit = {},
    onNetStop: () -> Unit = {},
) {
    val sync = SyncService(store, scope, platform, onNetStart, onNetStop)

    var items by mutableStateOf(store.visible()); private set
    var settings by mutableStateOf(store.settings); private set
    var vault by mutableStateOf(store.vault); private set
    var device by mutableStateOf(store.device); private set
    var peers by mutableStateOf(store.peers); private set
    /** Erhöht sich bei Änderungen durch den Sync (offene Seite neu laden). */
    var remoteRevision by mutableStateOf(0); private set
    /** Erhöht, wenn Bilder dazukommen (neu laden). */
    var attachRevision by mutableStateOf(0); private set

    var tab by mutableStateOf(Tab.NOTES)
    var notebookId by mutableStateOf<String?>(null)
    var pageId by mutableStateOf<String?>(null)
    var editing by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var query by mutableStateOf("")

    init {
        if (store.vault == null) store.setVault(Store.newVault())
        vault = store.vault
        if (store.all().isEmpty()) store.applyRemote(Welcome.items())
        store.onChange = { remote ->
            scope.launch(Dispatchers.Main) {
                items = store.visible(); peers = store.peers
                if (remote) { remoteRevision++; attachRevision++ }
            }
            sync.localChanged()
        }
        items = store.visible()
        notebookId = notebooks().firstOrNull()?.id
        sync.onJoined = { scope.launch(Dispatchers.Main) { refresh(); message = "Mit Tresor verbunden" } }
        scope.launch {
            sync.status.collect { peers = store.peers }
        }
    }

    private var watchJob: kotlinx.coroutines.Job? = null

    fun start() {
        rescan()
        if (settings.syncEnabled) sync.start()
        if (watchFiles && watchJob == null) watchJob = scope.launch(ioDispatcher) {
            while (true) { kotlinx.coroutines.delay(3000); runCatching { store.rescan() } }
        }
    }

    /** Änderungen von aussen an den Markdown-Dateien übernehmen. */
    fun rescan() { scope.launch(ioDispatcher) { runCatching { store.rescan() } } }
    fun stop() = sync.stop()

    fun refresh() {
        items = store.visible(); settings = store.settings; vault = store.vault; device = store.device; peers = store.peers
    }

    // ---------- Abfragen ----------

    fun notebooks() = items.filter { it.kind == Kind.NOTEBOOK }.sortedWith(compareBy<Item>({ it.order }, { it.title.lowercase() }))
    fun item(id: String?) = id?.let { i -> items.firstOrNull { it.id == i } }
    fun children(parent: String) = items.filter { it.kind == Kind.PAGE && it.parent == parent }
        .sortedWith(compareByDescending<Item> { it.pinned }.thenBy { it.order }.thenBy { it.created })

    /** Seiten eines Notizbuchs als Baum (Seite, Tiefe). [respectCollapsed]: zugeklappte Unterseiten weglassen. */
    fun pageTree(notebook: String, respectCollapsed: Boolean = false): List<Pair<Item, Int>> {
        val out = mutableListOf<Pair<Item, Int>>()
        fun walk(p: String, d: Int) {
            if (d > 8) return
            for (c in children(p)) { out += c to d; if (!respectCollapsed || c.id !in settings.collapsedPages) walk(c.id, d + 1) }
        }
        walk(notebook, 0)
        return out
    }

    fun hasChildren(id: String) = items.any { it.kind == Kind.PAGE && it.parent == id }

    fun toggleCollapsed(id: String) {
        val c = settings.collapsedPages
        updateSettings(settings.copy(collapsedPages = if (id in c) c - id else c + id))
    }

    // ---------- Import / Export ----------

    /**
     * Markdown-Dateien übernehmen. Einzelne Dateien landen im aktuellen Notizbuch,
     * ein Ordner wird zu einem neuen Notizbuch (Unterordner = Seiten mit Unterseiten).
     */
    /** Bild speichern (grosse Fotos werden verkleinert); gibt den Namen für ![[…]] zurück oder null. */
    suspend fun addImage(bytes: ByteArray): String? = withContext(ioDispatcher) {
        prepareImage(bytes)?.let { store.addAttachment(it) }
    }.also { if (it != null) attachRevision++ }

    fun importFiles(files: List<ImportFile>, folder: Boolean): Int {
        if (files.isEmpty()) return 0
        val new = mutableListOf<Item>()
        val now = nowMs()
        var order = 0.0
        fun mk(kind: Kind, parent: String?, title: String, body: String = "") =
            Item(newUuid(), kind, parent = parent, title = title, body = body, created = now + new.size, order = ++order).also { new += it }
        val containers = HashMap<String, String>()   // "a/b" -> Seiten-ID
        val root: String
        val skip: Int
        if (folder) { root = mk(Kind.NOTEBOOK, null, files.first().path.first()).id; skip = 1 }
        else { root = notebookId ?: notebooks().firstOrNull()?.id ?: mk(Kind.NOTEBOOK, null, "Importiert").id; skip = 0 }
        fun container(segs: List<String>): String {
            if (segs.isEmpty()) return root
            val key = segs.joinToString("/")
            return containers.getOrPut(key) {
                val parent = container(segs.dropLast(1))
                // gibt es eine gleichnamige importierte Datei auf derselben Ebene? Dann diese als Elternseite
                new.firstOrNull { it.parent == parent && it.title.equals(segs.last(), true) }?.id ?: mk(Kind.PAGE, parent, segs.last()).id
            }
        }
        for (f in files.sortedBy { it.path.size }) {
            val segs = f.path.drop(skip)
            if (segs.isEmpty()) continue
            val title = segs.last().replace(Regex("(?i)\\.(md|markdown|txt)$"), "")
            val parent = container(segs.dropLast(1))
            val key = (segs.dropLast(1) + title).joinToString("/")
            val body = stripPocketHeader(f.content.replace("\r\n", "\n"))
            val existing = containers[key]?.let { id -> new.firstOrNull { it.id == id } }
            if (existing != null) new[new.indexOf(existing)] = existing.copy(body = body)
            else containers[key] = mk(Kind.PAGE, parent, title, body).id
        }
        store.saveAll(new)
        items = store.visible()
        if (folder) notebookId = root
        return new.count { it.kind == Kind.PAGE }
    }

    private fun stripPocketHeader(t: String): String {
        if (!t.startsWith("---\n") || !t.contains("\nid:")) return t.trimEnd()
        val end = t.indexOf("\n---\n", 3)
        return if (end > 0) t.substring(end + 5).trimEnd() else t.trimEnd()
    }

    /** PDF einer Seite (mit Unterseiten) oder eines ganzen Notizbuchs. */
    fun exportPdf(id: String): ByteArray {
        val it = item(id) ?: return ByteArray(0)
        val doc = app.pocketnote.export.PdfDoc { ref -> store.attachment(ref)?.takeIf { f -> f.length() < 60_000_000 }?.readBytes()?.let { b -> jpegForPdf(b) } }
        if (it.kind == Kind.NOTEBOOK) {
            var first = true
            for ((p, _) in pageTree(it.id)) { doc.addPage(p.title, p.body, app.pocketnote.export.PdfDoc.metaLine(it.title, p.modified), !first); first = false }
            if (first) doc.addPage(it.title, "")
        } else {
            doc.addPage(it.title, it.body, app.pocketnote.export.PdfDoc.metaLine(notebookOf(it)?.title, it.modified))
            for ((p, _) in pageTree(it.id)) doc.addPage(p.title, p.body, app.pocketnote.export.PdfDoc.metaLine(notebookOf(it)?.title, p.modified), true)
        }
        return doc.bytes()
    }

    /** Seite als Markdown-Datei (ohne PocketNote-Kopf). */
    fun exportMd(id: String): ByteArray {
        val p = item(id) ?: return ByteArray(0)
        val b = p.body
        val text = if (b.trimStart().startsWith("# ")) b else "# ${p.title}\n\n$b"
        return text.encodeToByteArray()
    }

    fun fileName(id: String, ext: String) = (item(id)?.title?.ifBlank { "Ohne Titel" } ?: "Notiz").let { Store.safeName(it) } + ".$ext"


    fun notebookOf(page: Item?): Item? {
        var cur = page; var n = 0
        while (cur != null && cur.kind == Kind.PAGE && n++ < 10) cur = item(cur.parent)
        return cur?.takeIf { it.kind == Kind.NOTEBOOK }
    }

    fun findByTitle(t: String) = items.firstOrNull { it.kind == Kind.PAGE && it.title.equals(t.trim(), ignoreCase = true) }

    /** Seiten, die mit [[Titel]] auf [page] verlinken (Obsidian-"Backlinks"). */
    fun backlinks(page: Item): List<Item> {
        if (page.title.isBlank()) return emptyList()
        val needle = "[[" + page.title.lowercase()
        return items.filter { it.kind == Kind.PAGE && it.id != page.id && it.body.lowercase().let { b -> b.contains("$needle]]") || b.contains("$needle|") } }
    }

    fun tags(): List<Pair<String, Int>> = items.filter { it.kind == Kind.PAGE }
        .flatMap { Markdown.tags(it.body) }.groupingBy { it }.eachCount().toList().sortedByDescending { it.second }

    fun search(q: String): List<Item> {
        val t = q.trim().lowercase()
        if (t.isEmpty()) return emptyList()
        val words = t.split(Regex("\\s+"))
        return items.filter { it.kind == Kind.PAGE }.filter { p ->
            val hay = (p.title + "\n" + p.body).lowercase()
            words.all { hay.contains(it) }
        }.sortedWith(compareByDescending<Item> { it.title.lowercase().contains(t) }.thenByDescending { it.modified })
    }

    // ---------- Änderungen ----------

    fun save(i: Item): Item { val s = store.save(i); items = store.visible(); return s }

    fun newNotebook(title: String, color: Int = 0): Item {
        val n = save(Item(newUuid(), Kind.NOTEBOOK, title = title.ifBlank { "Notizbuch" }, color = color,
            order = (notebooks().maxOfOrNull { it.order } ?: 0.0) + 1))
        notebookId = n.id
        return n
    }

    fun newPage(parent: String, title: String = ""): Item {
        val p = save(Item(newUuid(), Kind.PAGE, parent = parent, title = title,
            order = (children(parent).maxOfOrNull { it.order } ?: 0.0) + 1))
        openPage(p.id, edit = true)
        return p
    }

    fun openPage(id: String, edit: Boolean = !settings.openInReadMode) {
        pageId = id
        notebookOf(item(id))?.let { notebookId = it.id }
        editing = edit
        tab = Tab.NOTES
    }

    /** Link [[Titel]] öffnen; gibt es die Seite nicht, wird sie im aktuellen Notizbuch angelegt. */
    fun openLink(title: String) {
        val t = title.substringBefore('|').trim()
        val p = findByTitle(t)
        if (p != null) openPage(p.id) else {
            val nb = notebookId ?: notebooks().firstOrNull()?.id ?: newNotebook("Notizen").id
            newPage(nb, t)
        }
    }

    /** Löscht einen Eintrag samt allen Unterseiten (als Grabstein, damit der Sync die Löschung verteilt). */
    fun delete(id: String) {
        val all = store.visible()
        val ids = mutableSetOf(id)
        var grew = true
        while (grew) { grew = false; for (i in all) if (i.parent in ids && ids.add(i.id)) grew = true }
        store.saveAll(all.filter { it.id in ids }.map { it.copy(deleted = true, body = "") })
        items = store.visible()
        if (pageId in ids) pageId = null
        if (notebookId in ids) notebookId = notebooks().firstOrNull()?.id
    }

    fun move(pageId: String, newParent: String) {
        val p = item(pageId) ?: return
        if (p.id == newParent) return
        save(p.copy(parent = newParent, order = (children(newParent).maxOfOrNull { it.order } ?: 0.0) + 1))
        notebookOf(item(pageId))?.let { notebookId = it.id }
    }

    fun updateSettings(s: Settings) {
        val wasSync = settings.syncEnabled
        store.updateSettings(s); settings = s
        if (s.syncEnabled && !wasSync) sync.start()
        if (!s.syncEnabled && wasSync) sync.stop()
    }

    fun renameDevice(name: String) { device = store.setDeviceName(name) }

    fun renameVault(name: String) { store.vault?.let { store.setVault(it.copy(name = name.ifBlank { it.name })); vault = store.vault } }

    /** Neuer Tresorschlüssel: alle anderen Geräte verlieren den Zugang (z. B. Handy verloren). */
    fun rotateVault() {
        sync.rotateVault()
        vault = store.vault; peers = store.peers
        message = "Neuer Schlüssel erzeugt – eigene Geräte jetzt neu koppeln"
    }

    fun joinWithRecovery(code: String): Boolean {
        val key = app.pocketnote.crypto.Crypto.parseRecoveryCode(code) ?: return false
        store.setVault(Vault(b64(key), vault?.name ?: "Meine Notizen", nowMs()))
        store.clearPeers()
        vault = store.vault; peers = store.peers
        sync.localChanged()
        return true
    }

    fun join(host: String, port: Int, code: String, done: (String?) -> Unit) {
        scope.launch {
            val r = runCatching { sync.join(host, port, code) }
            refresh()
            done(r.exceptionOrNull()?.let { it.message ?: it.toString() })
        }
    }

    /** Beitritt per gescanntem QR-Code: alle Adressen des anderen Geräts der Reihe nach versuchen. */
    fun joinQr(info: app.pocketnote.ui.PairQr.Info, done: (String?) -> Unit) {
        scope.launch {
            var err: String? = "Gerät nicht erreichbar (gleiches WLAN?)"
            for (h in info.hosts) {
                val r = runCatching { sync.join(h, info.port, info.code, info.secret) }
                if (r.isSuccess) { err = null; break }
                val m = r.exceptionOrNull()?.message
                if (m != null && !m.contains("connect", true) && !m.contains("timed out", true) && !m.contains("unreachable", true)) { err = m; break }
            }
            refresh()
            done(err)
        }
    }

    /** Alle Seiten als Markdown-Dateien (Ordner pro Notizbuch), z. B. für Obsidian. Veraltet: der Notizen-Ordner ist schon lesbar. */
    fun exportMarkdown(done: (String) -> Unit) {
        scope.launch {
            val r = withContext(ioDispatcher) {
                runCatching {
                    val root = File(exportDir, "PocketNote-Export").apply { deleteRecursively(); mkdirs() }
                    var n = 0
                    for (nb in notebooks()) {
                        val d = File(root, fileName(nb.title)).apply { mkdirs() }
                        for ((p, _) in pageTree(nb.id)) {
                            var f = File(d, fileName(p.title.ifBlank { "Ohne Titel" }) + ".md")
                            var k = 2
                            while (f.exists()) f = File(d, fileName(p.title.ifBlank { "Ohne Titel" }) + " $k.md").also { k++ }
                            f.writeText(p.body); n++
                        }
                    }
                    "$n Seiten exportiert nach ${root.absolutePath}"
                }.getOrElse { "Export fehlgeschlagen: ${it.message}" }
            }
            done(r)
        }
    }

    private fun fileName(s: String): String = s.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(80).ifEmpty { "_" }
}
