package app.pocketnote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.pocketnote.AppState
import app.pocketnote.LocalSnackbar
import app.pocketnote.UpdateCheck
import app.pocketnote.appVersion
import app.pocketnote.data.ThemeMode
import app.pocketnote.data.ThemeStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(a: AppState, bottomBar: @Composable () -> Unit) {
    val st = a.settings
    var rename by remember { mutableStateOf(false) }
    Scaffold(
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = { TopAppBar(colors = appBarColors(), title = { Text("Einstellungen", maxLines = 1) }) },
        bottomBar = bottomBar,
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Header("Design", Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (t in ThemeStyle.entries) FilterChip(st.style == t, { a.updateSettings(st.copy(style = t)) }, label = { Text(t.label, maxLines = 1) })
                }
                Header("Darstellung", Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in ThemeMode.entries) FilterChip(st.theme == t, { a.updateSettings(st.copy(theme = t)) }, label = { Text(t.label, maxLines = 1) })
                }
                Header("Schriftgrösse", Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((s, l) in listOf(0.9f to "Klein", 1f to "Normal", 1.15f to "Gross", 1.3f to "Sehr gross")) FilterChip(st.textScale == s, { a.updateSettings(st.copy(textScale = s)) }, label = { Text(l, maxLines = 1) })
                }

                Header("Editor", Modifier.padding(top = 8.dp))
                Toggle("Seiten im Lesemodus öffnen", "Aus: Seiten öffnen direkt zum Bearbeiten", st.openInReadMode) { a.updateSettings(st.copy(openInReadMode = it)) }
                Toggle("Schreibmaschinenschrift", "Gleich breite Zeichen beim Bearbeiten", st.monoEditor) { a.updateSettings(st.copy(monoEditor = it)) }

                Header("Gerät", Modifier.padding(top = 8.dp))
                Text(a.device.name, style = MaterialTheme.typography.bodyLarge)
                Hint("So erscheint dieses Gerät auf deinen anderen Geräten.")
                TextButton(onClick = { rename = true }) { Text("Umbenennen") }

                Header("Daten", Modifier.padding(top = 8.dp))
                Hint("Alles liegt lokal in ${a.store.dir.absolutePath}")
                OutlinedButton(onClick = { a.exportMarkdown { a.message = it } }) { Text("Als Markdown exportieren") }
                Hint("Ein Ordner pro Notizbuch, eine .md-Datei pro Seite (z. B. für Obsidian), unter ${a.exportDir.absolutePath}")

                Header("App", Modifier.padding(top = 8.dp))
                Text("PocketNote ${appVersion()} · ${a.platform}", style = MaterialTheme.typography.bodyLarge)
                UpdateCheck(auto = false)
                Hint(
                    "PocketNote speichert alle Notizen nur auf deinen Geräten und gleicht sie im lokalen Netzwerk verschlüsselt ab. " +
                        "Es gibt keinen Server und kein Konto.",
                    Modifier.padding(top = 8.dp, bottom = 24.dp),
                )
            }
        }
    }
    if (rename) TextDialog("Gerät umbenennen", a.device.name, onDismiss = { rename = false }) { a.renameDevice(it) }
}
