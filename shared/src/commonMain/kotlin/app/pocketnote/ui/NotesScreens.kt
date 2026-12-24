package app.pocketnote.ui

import app.pocketnote.platform.nowMs
import kotlinx.coroutines.launch

import androidx.compose.runtime.rememberCoroutineScope

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pocketnote.AppState
import app.pocketnote.FileActions
import app.pocketnote.LocalSnackbar
import app.pocketnote.Markdown
import app.pocketnote.Tab
import app.pocketnote.data.Item
import app.pocketnote.rememberFileActions
import app.pocketnote.ui.icons.ChevronLeft
import app.pocketnote.ui.icons.ChevronRight
import app.pocketnote.ui.icons.DeleteOutline
import app.pocketnote.ui.icons.DriveFileMove
import app.pocketnote.ui.icons.EditNote
import app.pocketnote.ui.icons.FileDownload
import app.pocketnote.ui.icons.FileUpload
import app.pocketnote.ui.icons.NoteAdd
import app.pocketnote.ui.icons.PictureAsPdf
import app.pocketnote.ui.icons.Palette
import androidx.compose.ui.draw.clip as drawClip
import app.pocketnote.ui.icons.PushPin
import app.pocketnote.ui.icons.Visibility
import kotlinx.coroutines.delay

// ---------------- Notizbücher (Handy) ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotebooksPane(a: AppState, onOpen: (String) -> Unit, modifier: Modifier = Modifier, bottomBar: @Composable () -> Unit = {}) {
    var create by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(colors = appBarColors(), title = { Text("Notizbücher", maxLines = 1) }, actions = {
            IconButton(onClick = { create = true }) { Icon(Icons.Rounded.Add, "Neues Notizbuch") }
        }) },
        bottomBar = bottomBar,
    ) { pad ->
        val nbs = a.notebooks()
        if (nbs.isEmpty()) EmptyHint("Noch kein Notizbuch.\nOben auf + tippen.", Modifier.padding(pad))
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
            items(nbs, key = { it.id }) { nb -> NotebookRow(a, nb, nb.id == a.notebookId, big = true) { onOpen(nb.id) } }
        }
    }
    if (create) NotebookDialog("Neues Notizbuch", null, { create = false }) { t, c -> onOpen(a.newNotebook(t, c).id) }
}

/** Zeile eines Notizbuchs mit Menü (Bearbeiten, Import, PDF, Löschen). */
@Composable
fun NotebookRow(a: AppState, nb: Item, selected: Boolean, big: Boolean, onClick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf(false) }
    val files = rememberFileActions()
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (big) 0.dp else 8.dp).clip(if (big) null else MaterialTheme.shapes.small)
            .background(if (selected) cs.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick).padding(start = if (big) 16.dp else 10.dp, end = 0.dp, top = if (big) 6.dp else 0.dp, bottom = if (big) 6.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (big) Box(Modifier.width(6.dp).height(32.dp).background(nbColor(nb.color), MaterialTheme.shapes.small)) else Dot(nbColor(nb.color), 9)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(nb.title, style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (big) Hint("${a.pageTree(nb.id).size} Seiten")
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = if (big) Modifier else Modifier.size(32.dp)) { Icon(Icons.Rounded.MoreVert, "Mehr", Modifier.size(if (big) 24.dp else 18.dp), tint = cs.onSurfaceVariant) }
            DropdownMenu(menu, { menu = false }) {
                MenuRow("Bearbeiten", Icons.Rounded.Palette) { menu = false; edit = true }
                MenuRow("Markdown importieren …", Icons.Rounded.FileUpload) { menu = false; a.notebookId = nb.id; importInto(a, files, false) }
                MenuRow("Als PDF exportieren", Icons.Rounded.PictureAsPdf) { menu = false; files.save(a.fileName(nb.id, "pdf"), "application/pdf", a.exportPdf(nb.id)) { r -> if (r != null) a.message = "Gespeichert: $r" } }
                MenuRow("Löschen", Icons.Rounded.DeleteOutline) { menu = false; del = true }
            }
        }
    }
    if (edit) NotebookDialog("Notizbuch bearbeiten", nb, { edit = false }) { t, c -> a.save(nb.copy(title = t.ifBlank { nb.title }, color = c)) }
    if (del) ConfirmDialog("Notizbuch löschen?", "\"${nb.title}\" und alle ${a.pageTree(nb.id).size} Seiten werden auf allen Geräten gelöscht.", "Löschen", { del = false }) { a.delete(nb.id) }
}

private fun Modifier.clip(shape: androidx.compose.ui.graphics.Shape?) = if (shape == null) this else this.drawClip(shape)

fun importInto(a: AppState, files: FileActions, folder: Boolean) {
    files.pickImport(folder) { list ->
        val n = a.importFiles(list, folder)
        a.message = if (n == 0) "Keine Markdown-Dateien gefunden" else "$n Seiten importiert"
    }
}

@Composable
fun MenuRow(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem({ Text(text) }, onClick, leadingIcon = { Icon(icon, null, Modifier.size(20.dp)) })
}

@Composable
fun NotebookDialog(title: String, nb: Item?, onDismiss: () -> Unit, onOk: (String, Int) -> Unit) {
    var t by remember { mutableStateOf(nb?.title ?: "") }
    var c by remember { mutableStateOf(nb?.color ?: 0) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                androidx.compose.material3.OutlinedTextField(t, { t = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ColorPicker(c) { c = it }
            }
        },
        confirmButton = { TextButton(onClick = { onOk(t, c); onDismiss() }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

// ---------------- Seitenliste ----------------

/** Seiten des Notizbuchs. Handy: mit Kopfzeile und +; PC: schlanke Spalte (einklappbar). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagesPane(a: AppState, nbId: String?, onNotebooks: (() -> Unit)?, modifier: Modifier = Modifier, onCollapse: (() -> Unit)? = null, bottomBar: @Composable () -> Unit = {}) {
    val nb = a.item(nbId)
    val wide = LocalWide.current
    val files = rememberFileActions()
    var addMenu by remember { mutableStateOf(false) }
    val list: @Composable (Modifier) -> Unit = { m ->
        if (nb == null) EmptyHint("Wähle ein Notizbuch.", m)
        else {
            val tree = a.pageTree(nb.id, respectCollapsed = true)
            if (tree.isEmpty()) EmptyHint("Noch keine Seiten.", m)
            LazyColumn(m.fillMaxSize(), contentPadding = PaddingValues(start = if (wide) 6.dp else 10.dp, end = if (wide) 6.dp else 10.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(if (wide || LocalSpec.current.layout == ListLayout.LIST) 0.dp else 6.dp)) {
                items(tree, key = { it.first.id }) { (p, depth) -> PageRow(a, p, depth, selected = p.id == a.pageId, compact = wide) }
            }
        }
    }
    if (wide) {
        Column(modifier.background(Panes.list())) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (nb != null) { Dot(nbColor(nb.color), 9); Spacer(Modifier.width(8.dp)) }
                Text(nb?.title ?: "Seiten", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (nb != null) Box {
                    IconButton(onClick = { addMenu = true }) { Icon(Icons.Rounded.NoteAdd, "Neue Seite") }
                    DropdownMenu(addMenu, { addMenu = false }) {
                        MenuRow("Neue Seite", Icons.Rounded.NoteAdd) { addMenu = false; a.newPage(nb.id) }
                        MenuRow("Markdown importieren …", Icons.Rounded.FileUpload) { addMenu = false; importInto(a, files, false) }
                    }
                }
                if (onCollapse != null) IconButton(onClick = onCollapse) { Icon(Icons.Rounded.ChevronLeft, "Seitenspalte einklappen") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            list(Modifier)
        }
        return
    }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = {
            TopAppBar(
                colors = appBarColors(),
                navigationIcon = { if (onNotebooks != null) IconButton(onClick = onNotebooks) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Notizbücher") } },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (nb != null) { Dot(nbColor(nb.color)); Spacer(Modifier.width(10.dp)) }
                        Text(nb?.title ?: "Seiten", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = {
                    if (nb != null) Box {
                        IconButton(onClick = { addMenu = true }) { Icon(Icons.Rounded.MoreVert, "Mehr") }
                        DropdownMenu(addMenu, { addMenu = false }) {
                            MenuRow("Markdown importieren …", Icons.Rounded.FileUpload) { addMenu = false; importInto(a, files, false) }
                            MenuRow("Ordner importieren …", Icons.Rounded.FileUpload) { addMenu = false; importInto(a, files, true) }
                            MenuRow("Notizbuch als PDF", Icons.Rounded.PictureAsPdf) { addMenu = false; files.save(a.fileName(nb.id, "pdf"), "application/pdf", a.exportPdf(nb.id)) { r -> if (r != null) a.message = "Gespeichert: $r" } }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (nb != null) ExtendedFloatingActionButton(onClick = { a.newPage(nb.id) }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("Seite") })
        },
        bottomBar = bottomBar,
    ) { pad -> list(Modifier.padding(pad)) }
}

@Composable
private fun PageRow(a: AppState, p: Item, depth: Int, selected: Boolean, compact: Boolean) {
    val spec = LocalSpec.current
    val cs = MaterialTheme.colorScheme
    val kids = a.hasChildren(p.id)
    val collapsed = p.id in a.settings.collapsedPages
    val chevron: @Composable () -> Unit = {
        if (kids) Icon(
            Icons.Rounded.KeyboardArrowDown, if (collapsed) "Unterseiten aufklappen" else "Unterseiten zuklappen",
            Modifier.size(22.dp).rotate(if (collapsed) -90f else 0f).clip(MaterialTheme.shapes.small).clickable { a.toggleCollapsed(p.id) },
            tint = cs.onSurfaceVariant,
        ) else Spacer(Modifier.width(22.dp))
    }
    if (compact) {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(if (selected) cs.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                .clickable { a.openPage(p.id) }.padding(start = (4 + depth * 16).dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            chevron()
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(p.title.ifBlank { "Ohne Titel" }, style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val pv = Markdown.preview(p.body, 70)
                if (pv.isNotEmpty() && depth == 0) Text(pv, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (p.pinned) Icon(Icons.Rounded.PushPin, "Angeheftet", Modifier.size(14.dp), tint = cs.secondary)
        }
        return
    }
    val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(start = (6 + depth * 18).dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            chevron()
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (p.pinned) { Icon(Icons.Rounded.PushPin, "Angeheftet", Modifier.size(14.dp), tint = cs.secondary); Spacer(Modifier.width(4.dp)) }
                    Text(p.title.ifBlank { "Ohne Titel" }, style = MaterialTheme.typography.titleMedium, fontWeight = if (depth == 0) spec.titleWeight else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val pv = Markdown.preview(p.body, 90)
                if (pv.isNotEmpty()) Text(pv, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p.modified > 1) Text(fmtTime(p.modified) + if (p.by.isNotEmpty()) " · ${p.by}" else "", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant.copy(alpha = 0.8f))
            }
        }
    }
    if (spec.layout == ListLayout.LIST) {
        Column(Modifier.clickable { a.openPage(p.id) }.background(if (selected) cs.secondaryContainer else cs.background)) { content(); HorizontalDivider(color = cs.outlineVariant) }
    } else {
        Card(
            onClick = { a.openPage(p.id) }, shape = MaterialTheme.shapes.medium, border = cardBorder(),
            colors = CardDefaults.cardColors(containerColor = if (selected) cs.secondaryContainer else cs.surfaceContainer),
        ) {
            Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                if (spec.layout == ListLayout.STRIPE) Box(Modifier.width(5.dp).fillMaxHeight().background(nbColor(a.notebookOf(p)?.color ?: 0)))
                Box(Modifier.weight(1f)) { content() }
            }
        }
    }
}

@Composable
private fun MoveDialog(a: AppState, p: Item, onDismiss: () -> Unit) {
    val blocked = buildSet { add(p.id); a.pageTree(p.id).forEach { add(it.first.id) } }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Verschieben nach") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                for (nb in a.notebooks()) {
                    item(key = nb.id) {
                        Row(Modifier.fillMaxWidth().clickable { a.move(p.id, nb.id); onDismiss() }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Dot(nbColor(nb.color)); Spacer(Modifier.width(10.dp)); Text(nb.title, fontWeight = FontWeight.Bold)
                        }
                    }
                    items(a.pageTree(nb.id).filter { it.first.id !in blocked }, key = { "m" + it.first.id }) { (t, d) ->
                        Text(
                            "↳ " + t.title.ifBlank { "Ohne Titel" },
                            Modifier.fillMaxWidth().clickable { a.move(p.id, t.id); onDismiss() }.padding(start = (20 + d * 16).dp, top = 8.dp, bottom = 8.dp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

// ---------------- Seite (lesen / bearbeiten) ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagePane(a: AppState, id: String?, onBack: (() -> Unit)?, modifier: Modifier = Modifier) {
    val page = a.item(id)
    if (id == null || page == null) {
        if (LocalWide.current) {
            Box(modifier.fillMaxSize().background(Panes.editor())) {
                EmptyHint(if (id == null) "Wähle links eine Seite oder lege eine neue an." else "Diese Seite wurde gelöscht.")
            }
        } else Scaffold(modifier, topBar = { TopAppBar(colors = appBarColors(), title = {}, navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück") } }) }) { pad ->
            EmptyHint(if (id == null) "Keine Seite ausgewählt." else "Diese Seite wurde gelöscht.", Modifier.padding(pad))
        }
        return
    }
    key(id) { PageEditor(a, page, onBack, modifier) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageEditor(a: AppState, initial: Item, onBack: (() -> Unit)?, modifier: Modifier) {
    val id = initial.id
    val wide = LocalWide.current
    var title by remember { mutableStateOf(initial.title) }
    val ed = remember { EditorState(initial.body) }
    ed.autoCorrect = a.settings.autoCorrect
    val imgScope = rememberCoroutineScope()
    val addImages: (List<ByteArray>) -> Unit = { list ->
        imgScope.launch {
            var bad = 0
            for (b in list) { val n = a.addImage(b); if (n == null) bad++ else ed.insertBlock("![[$n]]") }
            if (bad > 0) a.message = "Kein unterstütztes Bildformat"
        }
    }
    ed.onPasteImage = { addImages(listOf(it)) }
    var dirty by remember { mutableStateOf(false) }
    var savedAt by remember { mutableStateOf(0L) }
    var menu by remember { mutableStateOf(false) }
    var moveOf by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf(false) }
    val files = rememberFileActions()
    val cs = MaterialTheme.colorScheme
    val scale = a.settings.textScale

    fun persist() {
        val cur = a.store.get(id) ?: return
        if (cur.title != title || cur.body != ed.value.text) { a.save(cur.copy(title = title, body = ed.value.text)); savedAt = nowMs() }
        dirty = false
    }
    val persistNow by rememberUpdatedState(::persist)
    val isDirty by rememberUpdatedState(dirty)

    // Änderung von einem anderen Gerät / von aussen übernehmen, solange hier nichts ungespeichert ist
    LaunchedEffect(a.remoteRevision, a.items) {
        val p = a.store.get(id) ?: return@LaunchedEffect
        if (!dirty) {
            if (p.title != title) title = p.title
            if (p.body != ed.value.text) ed.reset(p.body)
        }
    }
    LaunchedEffect(title, ed.value.text) { if (ed.value.text != (a.store.get(id)?.body ?: "") || title != a.store.get(id)?.title) { dirty = true; delay(700); persist() } }
    DisposableEffect(Unit) { onDispose { if (isDirty) persistNow() } }

    val toggleMode = { if (dirty) persist(); a.editing = !a.editing }
    val actions: @Composable () -> Unit = {
        val tint = if (headerFilled()) cs.onPrimary else cs.onSurfaceVariant
        if (wide) Hint(if (dirty) "Speichert …" else if (savedAt > 0) "Gespeichert" else "", Modifier.padding(end = 8.dp))
        ModeToggle(a.editing, wide, tint) { toggleMode() }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Mehr", tint = tint) }
            DropdownMenu(menu, { menu = false }) {
                MenuRow("Unterseite hinzufügen", Icons.Rounded.NoteAdd) { menu = false; persist(); a.newPage(id) }
                val pinned = a.item(id)?.pinned == true
                MenuRow(if (pinned) "Nicht mehr anheften" else "Anheften", Icons.Rounded.PushPin) { menu = false; persist(); a.item(id)?.let { a.save(it.copy(pinned = !pinned)) } }
                MenuRow("Verschieben …", Icons.AutoMirrored.Rounded.DriveFileMove) { menu = false; persist(); moveOf = true }
                HorizontalDivider()
                MenuRow("Als PDF exportieren", Icons.Rounded.PictureAsPdf) { menu = false; persist(); files.save(a.fileName(id, "pdf"), "application/pdf", a.exportPdf(id)) { r -> if (r != null) a.message = "Gespeichert: $r" } }
                MenuRow("Als Markdown exportieren", Icons.Rounded.FileDownload) { menu = false; persist(); files.save(a.fileName(id, "md"), "text/markdown", a.exportMd(id)) { r -> if (r != null) a.message = "Gespeichert: $r" } }
                HorizontalDivider()
                MenuRow("Löschen", Icons.Rounded.DeleteOutline) { menu = false; del = true }
            }
        }
    }
    val crumbs = buildList {
        var cur = a.item(a.item(id)?.parent); var n = 0
        while (cur != null && n++ < 6) { add(0, cur.title); cur = a.item(cur.parent) }
    }.joinToString("  ›  ")

    val body: @Composable (Modifier) -> Unit = { m ->
        Column(m.fillMaxSize().background(Panes.editor())) {
            if (a.editing && wide) {
                EditorToolbar(ed, Modifier.padding(horizontal = 8.dp)) { files.pickImages(addImages) }
                HorizontalDivider(color = cs.outlineVariant)
            }
            val lq = if (a.editing) ed.linkQuery() else null
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 780.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = if (wide) 40.dp else 18.dp)) {
                    val titleStyle = MaterialTheme.typography.headlineMedium.copy(color = cs.onSurface, fontWeight = FontWeight.Bold, fontFamily = LocalSpec.current.headlineFont)
                    Spacer(Modifier.height(if (wide) 28.dp else 12.dp))
                    if (a.editing) {
                        BasicTextField(
                            title, { title = it.replace("\n", "") }, singleLine = true, textStyle = titleStyle, cursorBrush = SolidColor(cs.primary),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner -> Box { if (title.isEmpty()) Text("Titel", style = titleStyle.copy(color = cs.onSurfaceVariant.copy(alpha = 0.45f))); inner() } },
                        )
                    } else Text(title.ifBlank { "Ohne Titel" }, style = titleStyle, modifier = Modifier.clickable { a.editing = true })
                    val cur = a.item(id)
                    Hint(
                        listOfNotNull(
                            if ((cur?.modified ?: 0) > 1) "Geändert ${fmtTime(cur!!.modified)}" + (cur.by.takeIf { it.isNotEmpty() }?.let { " auf $it" } ?: "") else null,
                            "${wordCount(ed.value.text)} Wörter",
                        ).joinToString(" · "),
                        Modifier.padding(top = 4.dp, bottom = 16.dp),
                    )
                    if (a.editing) {
                        val st = MaterialTheme.typography.bodyLarge.let { it.copy(color = cs.onSurface, fontSize = it.fontSize * scale, lineHeight = it.lineHeight * scale * 1.05f, fontFamily = if (a.settings.monoEditor) FontFamily.Monospace else it.fontFamily) }
                        val hl = remember(cs) { MarkdownHighlight(cs.primary, cs.secondary, cs.onSurfaceVariant.copy(alpha = 0.55f), cs.surfaceVariant) }
                        BasicTextField(
                            ed.value, { ed.onType(it) }, textStyle = st, cursorBrush = SolidColor(cs.primary), visualTransformation = hl,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp).onPreviewKeyEvent { ed.onKey(it) },
                            decorationBox = { inner ->
                                Box {
                                    if (ed.value.text.isEmpty()) Text("Hier schreiben …\n\nTipp: # Überschrift, - Liste (Tab/Shift+Tab rückt ein/aus), - [ ] Aufgabe, [[Seite]] verlinkt, Bild über die Leiste oder Strg+V", style = st.copy(color = cs.onSurfaceVariant.copy(alpha = 0.5f)))
                                    inner()
                                }
                            },
                        )
                        ImageStrip(ed.value.text, Modifier.padding(top = 16.dp))
                    } else {
                        if (ed.value.text.isBlank()) Text("Leere Seite. Tippen zum Schreiben.", color = cs.onSurfaceVariant, modifier = Modifier.clickable { a.editing = true })
                        MarkdownView(
                            ed.value.text, scale,
                            exists = { a.findByTitle(it) != null },
                            onLink = { if (dirty) persist(); a.openLink(it) },
                            onTag = { a.query = "#$it"; a.tab = Tab.SEARCH },
                            onToggle = { line -> ed.apply(androidx.compose.ui.text.input.TextFieldValue(Markdown.toggleCheck(ed.value.text, line))); persist() },
                        )
                        val back = cur?.let { a.backlinks(it) }.orEmpty()
                        if (back.isNotEmpty()) {
                            HorizontalDivider(Modifier.padding(top = 24.dp, bottom = 8.dp), color = cs.outlineVariant)
                            Header("Verweise auf diese Seite")
                            for (b in back) Text("← " + b.title.ifBlank { "Ohne Titel" }, color = cs.primary, modifier = Modifier.fillMaxWidth().clickable { a.openPage(b.id) }.padding(vertical = 6.dp))
                        }
                    }
                    Spacer(Modifier.height(120.dp))
                }
            }
            if (lq != null) LinkSuggestions(lq, a.items.filter { it.kind == app.pocketnote.data.Kind.PAGE && it.id != id }.map { it.title }, { ed.completeLink(it) })
            if (a.editing && !wide) {
                HorizontalDivider(color = cs.outlineVariant)
                Surface(color = cs.surfaceContainer) { EditorToolbar(ed, Modifier.padding(vertical = 2.dp)) { files.pickImages(addImages) } }
            }
        }
    }

    if (wide) {
        Column(modifier.background(Panes.editor())) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(crumbs, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                actions()
            }
            HorizontalDivider(color = cs.outlineVariant)
            body(Modifier.weight(1f))
        }
    } else {
        Scaffold(
            modifier = modifier,
            snackbarHost = { SnackbarHost(LocalSnackbar.current) },
            topBar = {
                TopAppBar(
                    colors = appBarColors(),
                    navigationIcon = { if (onBack != null) IconButton(onClick = { if (dirty) persist(); onBack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück") } },
                    title = { Text(crumbs, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall) },
                    actions = { actions() },
                )
            },
        ) { pad -> body(Modifier.padding(pad).imePadding()) }
    }
    if (moveOf) MoveDialog(a, a.item(id) ?: initial) { moveOf = false }
    if (del) {
        val subs = a.pageTree(id).size
        ConfirmDialog("Seite löschen?", "\"${title.ifBlank { "Ohne Titel" }}\"" + (if (subs > 0) " und $subs Unterseiten" else "") + " wird auf allen Geräten gelöscht.", "Löschen", { del = false }) { a.delete(id) }
    }
}

/** Umschalter Bearbeiten / Lesen. */
@Composable
private fun ModeToggle(editing: Boolean, wide: Boolean, tint: androidx.compose.ui.graphics.Color, onToggle: () -> Unit) {
    if (wide) {
        val cs = MaterialTheme.colorScheme
        Row(Modifier.clip(MaterialTheme.shapes.small).background(cs.surfaceVariant).padding(2.dp)) {
            for ((on, label, icon) in listOf(Triple(true, "Bearbeiten", Icons.Rounded.EditNote), Triple(false, "Lesen", Icons.Rounded.Visibility))) {
                val sel = editing == on
                Row(
                    Modifier.clip(MaterialTheme.shapes.small).background(if (sel) cs.background else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable { if (!sel) onToggle() }.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, Modifier.size(16.dp), tint = if (sel) cs.primary else cs.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, color = if (sel) cs.onSurface else cs.onSurfaceVariant)
                }
            }
        }
    } else IconButton(onClick = onToggle) { Icon(if (editing) Icons.Rounded.Visibility else Icons.Rounded.EditNote, if (editing) "Lesen" else "Bearbeiten", tint = tint) }
}

private fun wordCount(s: String) = Regex("[\\p{L}\\d]+").findAll(s).count()

