package app.pocketnote.ui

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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pocketnote.AppState
import app.pocketnote.LocalSnackbar
import app.pocketnote.Markdown
import app.pocketnote.Tab
import app.pocketnote.data.Item
import app.pocketnote.data.Kind
import kotlinx.coroutines.delay

// ---------------- Notizbücher ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotebooksPane(a: AppState, onOpen: (String) -> Unit, modifier: Modifier = Modifier, bottomBar: @Composable () -> Unit = {}) {
    var create by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Item?>(null) }
    var del by remember { mutableStateOf<Item?>(null) }
    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(colors = appBarColors(), title = { Text("Notizbücher", maxLines = 1) }, actions = {
            IconButton(onClick = { create = true }) { Icon(Icons.Filled.Add, "Neues Notizbuch") }
        }) },
        bottomBar = bottomBar,
    ) { pad ->
        val nbs = a.notebooks()
        if (nbs.isEmpty()) EmptyHint("Noch kein Notizbuch.\nOben auf + tippen.", Modifier.padding(pad))
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
            items(nbs, key = { it.id }) { nb ->
                val sel = nb.id == a.notebookId
                var menu by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(nb.id) }
                        .background(if (sel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background)
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(6.dp).height(32.dp).background(nbColor(nb.color), MaterialTheme.shapes.small))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(nb.title, style = MaterialTheme.typography.titleMedium, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Hint("${a.pageTree(nb.id).size} Seiten")
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Mehr") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Bearbeiten") }, { menu = false; edit = nb })
                            DropdownMenuItem({ Text("Löschen") }, { menu = false; del = nb })
                        }
                    }
                }
            }
        }
    }
    if (create) NotebookDialog("Neues Notizbuch", null, { create = false }) { t, c -> onOpen(a.newNotebook(t, c).id) }
    edit?.let { nb -> NotebookDialog("Notizbuch bearbeiten", nb, { edit = null }) { t, c -> a.save(nb.copy(title = t.ifBlank { nb.title }, color = c)) } }
    del?.let { nb -> ConfirmDialog("Notizbuch löschen?", "\"${nb.title}\" und alle ${a.pageTree(nb.id).size} Seiten werden auf allen Geräten gelöscht.", "Löschen", { del = null }) { a.delete(nb.id) } }
}

@Composable
private fun NotebookDialog(title: String, nb: Item?, onDismiss: () -> Unit, onOk: (String, Int) -> Unit) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagesPane(a: AppState, nbId: String?, onNotebooks: (() -> Unit)?, modifier: Modifier = Modifier, bottomBar: @Composable () -> Unit = {}) {
    val nb = a.item(nbId)
    var moveOf by remember { mutableStateOf<Item?>(null) }
    var del by remember { mutableStateOf<Item?>(null) }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = {
            TopAppBar(
                colors = appBarColors(),
                navigationIcon = { if (onNotebooks != null) IconButton(onClick = onNotebooks) { Icon(Icons.AutoMirrored.Filled.List, "Notizbücher") } },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (nb != null) { Dot(nbColor(nb.color)); Spacer(Modifier.width(10.dp)) }
                        Text(nb?.title ?: "Seiten", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
            )
        },
        floatingActionButton = {
            if (nb != null) ExtendedFloatingActionButton(onClick = { a.newPage(nb.id) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Seite") })
        },
        bottomBar = bottomBar,
    ) { pad ->
        if (nb == null) { EmptyHint("Wähle ein Notizbuch.", Modifier.padding(pad)); return@Scaffold }
        val tree = a.pageTree(nb.id)
        if (tree.isEmpty()) EmptyHint("Noch keine Seiten.", Modifier.padding(pad))
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(if (LocalSpec.current.layout == ListLayout.LIST) 0.dp else 6.dp)) {
            items(tree, key = { it.first.id }) { (p, depth) ->
                PageRow(a, p, depth, selected = p.id == a.pageId, onMove = { moveOf = p }, onDelete = { del = p })
            }
        }
    }
    moveOf?.let { p -> MoveDialog(a, p) { moveOf = null } }
    del?.let { p ->
        val subs = a.pageTree(p.id).size
        ConfirmDialog("Seite löschen?", "\"${p.title.ifBlank { "Ohne Titel" }}\"" + (if (subs > 0) " und $subs Unterseiten" else "") + " wird auf allen Geräten gelöscht.", "Löschen", { del = null }) { a.delete(p.id) }
    }
}

@Composable
private fun PageRow(a: AppState, p: Item, depth: Int, selected: Boolean, onMove: () -> Unit, onDelete: () -> Unit) {
    val spec = LocalSpec.current
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(start = (12 + depth * 18).dp, end = 0.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (p.pinned) { Icon(Icons.Filled.Star, "Angeheftet", Modifier.size(14.dp), tint = cs.secondary); Spacer(Modifier.width(4.dp)) }
                    Text(
                        p.title.ifBlank { "Ohne Titel" }, style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (depth == 0) spec.titleWeight else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                val pv = Markdown.preview(p.body, 90)
                if (pv.isNotEmpty()) Text(pv, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p.modified > 1) Text(fmtTime(p.modified) + if (p.by.isNotEmpty()) " · ${p.by}" else "", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant.copy(alpha = 0.8f))
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Mehr") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Unterseite hinzufügen") }, { menu = false; a.newPage(p.id) })
                    DropdownMenuItem({ Text(if (p.pinned) "Nicht mehr anheften" else "Anheften") }, { menu = false; a.save(p.copy(pinned = !p.pinned)) })
                    DropdownMenuItem({ Text("Verschieben …") }, { menu = false; onMove() })
                    DropdownMenuItem({ Text("Löschen") }, { menu = false; onDelete() })
                }
            }
        }
    }
    val click = Modifier.clickable { a.openPage(p.id) }
    if (spec.layout == ListLayout.LIST) {
        Column(click.background(if (selected) cs.secondaryContainer else cs.background)) { content(); HorizontalDivider(color = cs.outlineVariant) }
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
    // Ziele: alle Notizbücher und Seiten, ausser die Seite selbst und ihre Unterseiten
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
        Scaffold(modifier, topBar = { TopAppBar(colors = appBarColors(), title = {}, navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } }) }) { pad ->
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
    var title by remember { mutableStateOf(initial.title) }
    var body by remember { mutableStateOf(TextFieldValue(initial.body)) }
    var dirty by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val scale = a.settings.textScale

    fun persist() {
        val cur = a.store.get(id) ?: return
        if (cur.title != title || cur.body != body.text) a.save(cur.copy(title = title, body = body.text))
        dirty = false
    }
    val persistNow by rememberUpdatedState(::persist)
    val isDirty by rememberUpdatedState(dirty)

    // Änderung von einem anderen Gerät übernehmen, solange hier nichts ungespeichert ist
    LaunchedEffect(a.remoteRevision) {
        val p = a.store.get(id) ?: return@LaunchedEffect
        if (!dirty) {
            if (p.title != title) title = p.title
            if (p.body != body.text) body = TextFieldValue(p.body, TextRange(minOf(body.selection.end, p.body.length)))
        }
    }
    // automatisch speichern
    LaunchedEffect(title, body.text) { if (dirty) { delay(600); persist() } }
    DisposableEffect(Unit) { onDispose { if (isDirty) persistNow() } }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = {
            TopAppBar(
                colors = appBarColors(),
                navigationIcon = { if (onBack != null) IconButton(onClick = { if (dirty) persist(); onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
                title = {
                    val nb = a.notebookOf(a.item(id))
                    Text(nb?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                },
                actions = {
                    TextButton(onClick = { if (dirty) persist(); a.editing = !a.editing }) {
                        Icon(if (a.editing) Icons.Filled.Check else Icons.Filled.Edit, null, tint = if (LocalSpec.current.filledHeader) cs.onPrimary else cs.primary)
                        Spacer(Modifier.width(6.dp))
                        Text(if (a.editing) "Fertig" else "Bearbeiten", color = if (LocalSpec.current.filledHeader) cs.onPrimary else cs.primary)
                    }
                },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 860.dp).fillMaxSize().padding(horizontal = 18.dp)) {
                val titleStyle = MaterialTheme.typography.headlineMedium.copy(color = cs.onSurface, fontWeight = FontWeight.Bold, fontFamily = LocalSpec.current.headlineFont)
                if (a.editing) {
                    BasicTextField(
                        title, { title = it; dirty = true }, singleLine = true, textStyle = titleStyle, cursorBrush = SolidColor(cs.primary),
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                        decorationBox = { inner -> Box { if (title.isEmpty()) Text("Titel", style = titleStyle.copy(color = cs.onSurfaceVariant.copy(alpha = 0.5f))); inner() } },
                    )
                    EditToolbar(body) { body = it; dirty = true }
                    HorizontalDivider(color = cs.outlineVariant)
                    val st = MaterialTheme.typography.bodyLarge.let { it.copy(color = cs.onSurface, fontSize = it.fontSize * scale, lineHeight = it.lineHeight * scale, fontFamily = if (a.settings.monoEditor) FontFamily.Monospace else it.fontFamily) }
                    BasicTextField(
                        body, { if (it.text != body.text) dirty = true; body = it }, textStyle = st, cursorBrush = SolidColor(cs.primary),
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 10.dp),
                        decorationBox = { inner -> Box { if (body.text.isEmpty()) Text("Schreib los … (Markdown: # Titel, **fett**, - Liste, - [ ] Aufgabe, [[Seite]])", style = st.copy(color = cs.onSurfaceVariant.copy(alpha = 0.6f))); inner() } },
                    )
                } else {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Text(title.ifBlank { "Ohne Titel" }, style = titleStyle, modifier = Modifier.padding(top = 12.dp).clickable { a.editing = true })
                        val cur = a.item(id)
                        Hint("Geändert ${fmtTime(cur?.modified ?: 0)}" + (cur?.by?.takeIf { it.isNotEmpty() }?.let { " auf $it" } ?: ""), Modifier.padding(bottom = 10.dp))
                        if (body.text.isBlank()) Text("Leere Seite. Auf Bearbeiten tippen.", color = cs.onSurfaceVariant, modifier = Modifier.clickable { a.editing = true })
                        MarkdownView(
                            body.text, scale,
                            exists = { a.findByTitle(it) != null },
                            onLink = { if (dirty) persist(); a.openLink(it) },
                            onTag = { a.query = "#$it"; a.tab = Tab.SEARCH },
                            onToggle = { line -> body = TextFieldValue(Markdown.toggleCheck(body.text, line)); dirty = true; persist() },
                        )
                        val back = cur?.let { a.backlinks(it) }.orEmpty()
                        if (back.isNotEmpty()) {
                            HorizontalDivider(Modifier.padding(top = 24.dp, bottom = 8.dp), color = cs.outlineVariant)
                            Header("Verweise auf diese Seite")
                            for (b in back) Text(
                                "← " + b.title.ifBlank { "Ohne Titel" }, color = cs.primary,
                                modifier = Modifier.fillMaxWidth().clickable { a.openPage(b.id) }.padding(vertical = 6.dp),
                            )
                        }
                        Spacer(Modifier.height(48.dp))
                    }
                }
            }
        }
    }
}

/** Schnellknöpfe für Markdown im Bearbeiten-Modus. */
@Composable
private fun EditToolbar(v: TextFieldValue, onChange: (TextFieldValue) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        TB("H1") { onChange(linePrefix(v, "# ")) }
        TB("H2") { onChange(linePrefix(v, "## ")) }
        TB("B") { onChange(wrap(v, "**")) }
        TB("I") { onChange(wrap(v, "*")) }
        TB("S") { onChange(wrap(v, "~~")) }
        TB("•") { onChange(linePrefix(v, "- ")) }
        TB("1.") { onChange(linePrefix(v, "1. ")) }
        TB("☐") { onChange(linePrefix(v, "- [ ] ")) }
        TB("❝") { onChange(linePrefix(v, "> ")) }
        TB("[[ ]]") { onChange(wrap(v, "[[", "]]")) }
        TB("</>") { onChange(wrap(v, "`")) }
        TB("—") { onChange(insert(v, "\n---\n")) }
    }
}

@Composable
private fun TB(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(label, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Modifier.horizontalScrollCompat() = this.then(Modifier.horizontalScroll(rememberScrollState()))

private fun wrap(v: TextFieldValue, l: String, r: String = l): TextFieldValue {
    val s = v.selection.min; val e = v.selection.max
    val t = v.text.substring(0, s) + l + v.text.substring(s, e) + r + v.text.substring(e)
    return TextFieldValue(t, if (s == e) TextRange(s + l.length) else TextRange(s + l.length, e + l.length))
}

private fun insert(v: TextFieldValue, s: String): TextFieldValue {
    val p = v.selection.max
    return TextFieldValue(v.text.substring(0, p) + s + v.text.substring(p), TextRange(p + s.length))
}

private fun linePrefix(v: TextFieldValue, prefix: String): TextFieldValue {
    val start = v.text.lastIndexOf('\n', (v.selection.min - 1).coerceAtLeast(0)).let { if (v.selection.min == 0) 0 else it + 1 }.coerceAtLeast(0)
    val line = v.text.substring(start).substringBefore('\n')
    return if (line.startsWith(prefix)) {
        TextFieldValue(v.text.substring(0, start) + v.text.substring(start + prefix.length), TextRange((v.selection.max - prefix.length).coerceAtLeast(start)))
    } else {
        TextFieldValue(v.text.substring(0, start) + prefix + v.text.substring(start), TextRange(v.selection.max + prefix.length))
    }
}
