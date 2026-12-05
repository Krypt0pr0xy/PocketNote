package app.pocketnote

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
import java.io.File
import java.util.UUID

enum class Tab(val label: String) { NOTES("Notizen"), SEARCH("Suche"), SYNC("Sync"), SETTINGS("Einstellungen") }

/** Zustand der Oberfläche, gemeinsam für Android und PC. */
class AppState(
    val store: Store,
    val scope: CoroutineScope,
    val platform: String,
    /** Zielordner für den Markdown-Export. */
    val exportDir: File,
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
                if (remote) remoteRevision++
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

    fun start() { if (settings.syncEnabled) sync.start() }
    fun stop() = sync.stop()

    fun refresh() {
        items = store.visible(); settings = store.settings; vault = store.vault; device = store.device; peers = store.peers
    }

    // ---------- Abfragen ----------

    fun notebooks() = items.filter { it.kind == Kind.NOTEBOOK }.sortedWith(compareBy<Item>({ it.order }, { it.title.lowercase() }))
    fun item(id: String?) = id?.let { i -> items.firstOrNull { it.id == i } }
    fun children(parent: String) = items.filter { it.kind == Kind.PAGE && it.parent == parent }
        .sortedWith(compareByDescending<Item> { it.pinned }.thenBy { it.order }.thenBy { it.created })

    /** Seiten eines Notizbuchs als Baum (Seite, Tiefe). */
    fun pageTree(notebook: String): List<Pair<Item, Int>> {
        val out = mutableListOf<Pair<Item, Int>>()
        fun walk(p: String, d: Int) { if (d > 6) return; for (c in children(p)) { out += c to d; walk(c.id, d + 1) } }
        walk(notebook, 0)
        return out
    }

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
        val n = save(Item(UUID.randomUUID().toString(), Kind.NOTEBOOK, title = title.ifBlank { "Notizbuch" }, color = color,
            order = (notebooks().maxOfOrNull { it.order } ?: 0.0) + 1))
        notebookId = n.id
        return n
    }

    fun newPage(parent: String, title: String = ""): Item {
        val p = save(Item(UUID.randomUUID().toString(), Kind.PAGE, parent = parent, title = title,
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
        for (i in all.filter { it.id in ids }) store.save(i.copy(deleted = true, body = "", title = i.title))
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

    fun joinWithRecovery(code: String): Boolean {
        val key = app.pocketnote.crypto.Crypto.parseRecoveryCode(code) ?: return false
        store.setVault(Vault(java.util.Base64.getEncoder().encodeToString(key), vault?.name ?: "Meine Notizen", System.currentTimeMillis()))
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

    /** Alle Seiten als Markdown-Dateien (Ordner pro Notizbuch), z. B. für Obsidian. */
    fun exportMarkdown(done: (String) -> Unit) {
        scope.launch {
            val r = withContext(Dispatchers.IO) {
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

    private fun fileName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(80).ifEmpty { "_" }
}
