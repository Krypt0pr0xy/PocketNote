package app.pocketnote

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.pocketnote.ui.NotebooksPane
import app.pocketnote.ui.PagePane
import app.pocketnote.ui.PagesPane
import app.pocketnote.ui.SearchScreen
import app.pocketnote.ui.SettingsScreen
import app.pocketnote.ui.SyncScreen

/** Gemeinsame Snackbar für Meldungen aus [AppState.message]. */
val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }

/**
 * Hauptlayout. Schmal (Handy): Notizbücher → Seiten → Seite, Leiste unten.
 * Breit (PC/Tablet): Leiste links, Notizbücher | Seiten | Seite nebeneinander (wie OneNote).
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
    CompositionLocalProvider(LocalSnackbar provides snack) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 1000.dp
            val medium = maxWidth >= 640.dp
            val narrowBack = !medium && (a.pageId != null || showNotebooks || a.tab != Tab.NOTES)
            PlatformBackHandler(enabled = narrowBack || (medium && a.tab != Tab.NOTES)) {
                when {
                    a.tab != Tab.NOTES -> a.tab = Tab.NOTES
                    a.pageId != null -> a.pageId = null
                    showNotebooks -> showNotebooks = false
                }
            }
            if (medium) {
                Row(Modifier.fillMaxSize()) {
                    Rail(a)
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (a.tab == Tab.NOTES) {
                        if (wide) {
                            NotebooksPane(a, { a.notebookId = it }, Modifier.width(250.dp).fillMaxHeight())
                            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        if (!wide && showNotebooks) {
                            NotebooksPane(a, { a.notebookId = it; showNotebooks = false }, Modifier.width(320.dp).fillMaxHeight())
                        } else {
                            PagesPane(a, a.notebookId, if (wide) null else ({ showNotebooks = true }), Modifier.width(if (wide) 330.dp else 300.dp).fillMaxHeight())
                        }
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        PagePane(a, a.pageId, null, Modifier.weight(1f).fillMaxHeight())
                    } else Box(Modifier.weight(1f)) { Content(a) {} }
                }
            } else {
                when {
                    a.tab != Tab.NOTES -> Content(a) { BottomBar(a) }
                    a.pageId != null -> PagePane(a, a.pageId, { a.pageId = null })
                    showNotebooks || a.notebookId == null -> NotebooksPane(a, { a.notebookId = it; showNotebooks = false }, bottomBar = { BottomBar(a) })
                    else -> PagesPane(a, a.notebookId, { showNotebooks = true }, bottomBar = { BottomBar(a) })
                }
            }
        }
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
private fun TabIcon(a: AppState, t: Tab) {
    val st by a.sync.status.collectAsState()
    when (t) {
        Tab.NOTES -> Icon(Icons.AutoMirrored.Filled.List, null)
        Tab.SEARCH -> Icon(Icons.Filled.Search, null)
        Tab.SYNC -> BadgedBox(badge = { if (st.online.isNotEmpty()) Badge { Text("${st.online.size}") } }) { Icon(Icons.Filled.Refresh, null) }
        Tab.SETTINGS -> Icon(Icons.Filled.Settings, null)
    }
}

@Composable
private fun BottomBar(a: AppState) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        for (t in Tab.entries) NavigationBarItem(
            selected = a.tab == t, onClick = { a.tab = t },
            icon = { TabIcon(a, t) }, label = { Text(t.label, maxLines = 1, softWrap = false) },
            colors = NavigationBarItemDefaults.colors(
                indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedIconColor = MaterialTheme.colorScheme.onSurface,
                selectedTextColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

@Composable
private fun Rail(a: AppState) {
    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        for (t in Tab.entries) NavigationRailItem(
            selected = a.tab == t, onClick = { a.tab = t },
            icon = { TabIcon(a, t) }, label = { Text(t.label, maxLines = 1, softWrap = false) },
            colors = NavigationRailItemDefaults.colors(
                indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedIconColor = MaterialTheme.colorScheme.onSurface,
                selectedTextColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}
