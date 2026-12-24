package app.pocketnote.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pocketnote.AppState
import app.pocketnote.Markdown

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(a: AppState, bottomBar: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Scaffold(
        topBar = { TopAppBar(colors = appBarColors(), title = { Text("Suche", maxLines = 1) }) },
        bottomBar = bottomBar,
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 820.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                OutlinedTextField(
                    a.query, { a.query = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                    placeholder = { Text("In allen Notizen suchen …") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (a.query.isNotEmpty()) IconButton(onClick = { a.query = "" }) { Icon(Icons.Filled.Clear, "Leeren") } },
                )
                val results = a.search(a.query)
                if (a.query.isBlank()) {
                    val tags = a.tags()
                    Header("Schlagwörter", Modifier.padding(top = 16.dp, bottom = 8.dp))
                    if (tags.isEmpty()) Hint("Noch keine. Schreib #wort in eine Seite.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((t, n) in tags) TagChip(t, n) { a.query = "#$t" }
                    }
                    Header("Zuletzt geändert", Modifier.padding(top = 20.dp, bottom = 4.dp))
                }
                val list = if (a.query.isBlank()) a.items.filter { it.kind == app.pocketnote.data.Kind.PAGE }.sortedByDescending { it.modified }.take(15) else results
                if (a.query.isNotBlank()) Hint("${results.size} Treffer", Modifier.padding(vertical = 8.dp))
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(list, key = { it.id }) { p ->
                        val nb = a.notebookOf(p)
                        Column(Modifier.fillMaxWidth().clickable { a.openPage(p.id) }.padding(vertical = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (nb != null) { Dot(nbColor(nb.color), 8); Spacer(Modifier.width(6.dp)); Hint(nb.title); Spacer(Modifier.width(8.dp)) }
                                Hint(fmtTime(p.modified))
                            }
                            Text(p.title.ifBlank { "Ohne Titel" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(snippet(p.body, a.query), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        HorizontalDivider(color = cs.outlineVariant)
                    }
                }
            }
        }
    }
}

/** Ausschnitt um den ersten Treffer. */
private fun snippet(body: String, q: String): String {
    val w = q.trim().split(Regex("\\s+")).firstOrNull()?.lowercase().orEmpty()
    val i = if (w.isEmpty()) -1 else body.lowercase().indexOf(w)
    if (i < 0) return Markdown.preview(body, 160)
    val s = (i - 50).coerceAtLeast(0)
    return (if (s > 0) "… " else "") + body.substring(s, (i + 110).coerceAtMost(body.length)).replace('\n', ' ')
}
