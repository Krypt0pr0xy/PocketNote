package app.pocketnote

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pocketnote.ui.Dot
import app.pocketnote.ui.LocalWide
import app.pocketnote.ui.NotebookDialog
import app.pocketnote.ui.NotebookRow
import app.pocketnote.ui.NotebooksPane
import app.pocketnote.ui.PagePane
import app.pocketnote.ui.PagesPane
import app.pocketnote.ui.SearchScreen
import app.pocketnote.ui.SettingsScreen
import app.pocketnote.ui.SyncScreen
import app.pocketnote.ui.icons.ChevronLeft
import app.pocketnote.ui.icons.ChevronRight
import app.pocketnote.ui.icons.MenuBook
import app.pocketnote.ui.icons.Sync
import app.pocketnote.ui.nbColor

/** Gemeinsame Snackbar für Meldungen aus [AppState.message]. */
val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }

/**
 * Hauptlayout. Schmal (Handy): Notizbücher → Seiten → Seite, Leiste unten.
 * Breit (PC/Tablet): Seitenleiste | Seiten | Seite, beide Spalten links einklappbar.
 */
@Composable
fun Main(a: AppState) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(a.message) {
        val m = a.message ?: return@LaunchedEffect
        snack.currentSnackbarData?.dismiss()
        snack.showSnackbar(m)
        if (a.message == m) a.message = null
    }
    var showNotebooks by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalSnackbar provides snack, app.pocketnote.ui.LocalAttachments provides app.pocketnote.ui.Attachments(a.store::attachment, a.attachRevision)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 860.dp
            PlatformBackHandler(enabled = a.tab != Tab.NOTES || (!wide && (a.pageId != null || showNotebooks))) {
                when {
                    a.tab != Tab.NOTES -> a.tab = Tab.NOTES
                    a.pageId != null -> a.pageId = null
                    showNotebooks -> showNotebooks = false
                }
            }
            if (wide) CompositionLocalProvider(LocalWide provides true) {
                Box(Modifier.fillMaxSize()) {
                    DesktopShell(a)
                    SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(16.dp))
                }
            } else when {
                a.tab != Tab.NOTES -> Content(a) { BottomBar(a) }
                a.pageId != null -> PagePane(a, a.pageId, { a.pageId = null })
                showNotebooks || a.notebookId == null -> NotebooksPane(a, { a.notebookId = it; showNotebooks = false }, bottomBar = { BottomBar(a) })
                else -> PagesPane(a, a.notebookId, { showNotebooks = true }, bottomBar = { BottomBar(a) })
            }
        }
    }
}

@Composable
private fun DesktopShell(a: AppState) {
    val cs = MaterialTheme.colorScheme
    val s = a.settings
    Row(Modifier.fillMaxSize()) {
        Sidebar(a, s.sidebarCollapsed) { a.updateSettings(a.settings.copy(sidebarCollapsed = it)) }
        VerticalDivider(color = cs.outlineVariant)
        if (a.tab == Tab.NOTES) {
            if (s.pagesCollapsed) {
                Column(Modifier.width(44.dp).fillMaxHeight().background(app.pocketnote.ui.Panes.list()), horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(onClick = { a.updateSettings(a.settings.copy(pagesCollapsed = false)) }, Modifier.padding(top = 4.dp)) { Icon(Icons.Rounded.ChevronRight, "Seitenspalte ausklappen") }
                    a.notebookId?.let { nb -> IconButton(onClick = { a.newPage(nb) }) { Icon(Icons.Rounded.Add, "Neue Seite") } }
                }
            } else {
                PagesPane(a, a.notebookId, null, Modifier.width(290.dp).fillMaxHeight(), onCollapse = { a.updateSettings(a.settings.copy(pagesCollapsed = true)) })
            }
            VerticalDivider(color = cs.outlineVariant)
            PagePane(a, a.pageId, null, Modifier.weight(1f).fillMaxHeight())
        } else Box(Modifier.weight(1f)) { Content(a) {} }
    }
}

/** PC-Seitenleiste: Navigation + Notizbücher. Eingeklappt nur Symbole. */
@Composable
private fun Sidebar(a: AppState, collapsed: Boolean, setCollapsed: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val st by a.sync.status.collectAsState()
    var create by remember { mutableStateOf(false) }
    val online = st.online.size
    val syncLabel = when {
        !a.settings.syncEnabled -> "aus"
        st.syncing.isNotEmpty() -> "gleicht ab …"
        online > 0 -> "$online online"
        else -> ""
    }
    if (collapsed) {
        Column(Modifier.width(56.dp).fillMaxHeight().background(app.pocketnote.ui.Panes.sidebar()), horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = { setCollapsed(false) }, Modifier.padding(top = 4.dp)) { Icon(Icons.Rounded.ChevronRight, "Seitenleiste ausklappen") }
            RailIcon(Icons.Rounded.Search, "Suche", a.tab == Tab.SEARCH) { a.tab = Tab.SEARCH }
            BadgedBox(badge = { if (online > 0) Badge { Text("$online") } }) { RailIcon(Icons.Rounded.Sync, "Sync", a.tab == Tab.SYNC) { a.tab = Tab.SYNC } }
            RailIcon(Icons.Rounded.Settings, "Einstellungen", a.tab == Tab.SETTINGS) { a.tab = Tab.SETTINGS }
            Spacer(Modifier.height(12.dp))
            LazyColumn(horizontalAlignment = Alignment.CenterHorizontally) {
                items(a.notebooks(), key = { it.id }) { nb ->
                    val sel = a.tab == Tab.NOTES && nb.id == a.notebookId
                    Box(
                        Modifier.padding(vertical = 3.dp).size(36.dp).clip(MaterialTheme.shapes.small).background(if (sel) cs.secondaryContainer else Color.Transparent)
                            .clickable { a.notebookId = nb.id; a.tab = Tab.NOTES },
                        contentAlignment = Alignment.Center,
                    ) { Text(nb.title.take(1).uppercase(), color = nbColor(nb.color), fontWeight = FontWeight.Bold) }
                }
            }
        }
        return
    }
    Column(Modifier.width(250.dp).fillMaxHeight().background(app.pocketnote.ui.Panes.sidebar())) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(20.dp), tint = cs.primary)
            Spacer(Modifier.width(10.dp))
            Text("PocketNote", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { setCollapsed(true) }) { Icon(Icons.Rounded.ChevronLeft, "Seitenleiste einklappen", tint = cs.onSurfaceVariant) }
        }
        NavRow(Icons.Rounded.Search, "Suche", "", a.tab == Tab.SEARCH) { a.tab = Tab.SEARCH }
        NavRow(Icons.Rounded.Sync, "Sync", syncLabel, a.tab == Tab.SYNC, dot = if (online > 0) Color(0xFF2EA66F) else null) { a.tab = Tab.SYNC }
        NavRow(Icons.Rounded.Settings, "Einstellungen", "", a.tab == Tab.SETTINGS) { a.tab = Tab.SETTINGS }
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 18.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("NOTIZBÜCHER", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = { create = true }, Modifier.size(30.dp)) { Icon(Icons.Rounded.Add, "Neues Notizbuch", Modifier.size(18.dp), tint = cs.onSurfaceVariant) }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(a.notebooks(), key = { it.id }) { nb ->
                NotebookRow(a, nb, a.tab == Tab.NOTES && nb.id == a.notebookId, big = false) { a.notebookId = nb.id; a.tab = Tab.NOTES }
            }
        }
        Text(
            a.vault?.name ?: "", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
    if (create) NotebookDialog("Neues Notizbuch", null, { create = false }) { t, c -> a.newNotebook(t, c); a.tab = Tab.NOTES }
}

@Composable
private fun NavRow(icon: ImageVector, label: String, extra: String, selected: Boolean, dot: Color? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp).clip(MaterialTheme.shapes.small)
            .background(if (selected) cs.secondaryContainer else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(19.dp), tint = if (selected) cs.primary else cs.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
        if (dot != null) { Dot(dot, 7); Spacer(Modifier.width(6.dp)) }
        if (extra.isNotEmpty()) Text(extra, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun RailIcon(icon: ImageVector, desc: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    IconButton(onClick = onClick, Modifier.padding(vertical = 2.dp).clip(MaterialTheme.shapes.small).background(if (selected) cs.secondaryContainer else Color.Transparent)) {
        Icon(icon, desc, tint = if (selected) cs.primary else cs.onSurfaceVariant)
    }
}

@Composable
private fun Content(a: AppState, bottomBar: @Composable () -> Unit) {
    when (a.tab) {
        Tab.SEARCH -> SearchScreen(a, bottomBar)
        Tab.SYNC -> SyncScreen(a, bottomBar)
        Tab.SETTINGS -> SettingsScreen(a, bottomBar)
        Tab.NOTES -> {}
    }
}

@Composable
private fun BottomBar(a: AppState) {
    val st by a.sync.status.collectAsState()
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        for (t in Tab.entries) NavigationBarItem(
            selected = a.tab == t, onClick = { a.tab = t },
            icon = {
                when (t) {
                    Tab.NOTES -> Icon(Icons.AutoMirrored.Rounded.MenuBook, null)
                    Tab.SEARCH -> Icon(Icons.Rounded.Search, null)
                    Tab.SYNC -> BadgedBox(badge = { if (st.online.isNotEmpty()) Badge { Text("${st.online.size}") } }) { Icon(Icons.Rounded.Sync, null) }
                    Tab.SETTINGS -> Icon(Icons.Rounded.Settings, null)
                }
            },
            label = { Text(t.label, maxLines = 1, softWrap = false) },
            colors = NavigationBarItemDefaults.colors(
                indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedIconColor = MaterialTheme.colorScheme.onSurface,
                selectedTextColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}
