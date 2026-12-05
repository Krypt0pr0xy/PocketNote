package app.pocketnote

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.system.exitProcess

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // PC: Esc im Fenster (siehe desktop/Main.kt) und Zurück-Pfeile in den Ansichten
    val holder = LocalBack.current ?: return
    val cb by androidx.compose.runtime.rememberUpdatedState(onBack)
    androidx.compose.runtime.DisposableEffect(holder, enabled) {
        val f: () -> Unit = { cb() }
        if (enabled) holder.value = f
        onDispose { if (holder.value === f) holder.value = null }
    }
}

/** Fenster setzt hier die aktuelle Zurück-Aktion für die Esc-Taste. */
class BackHolder { var value: (() -> Unit)? = null }
val LocalBack = androidx.compose.runtime.staticCompositionLocalOf<BackHolder?> { null }

@Composable
actual fun appVersion(): String = DesktopInfo.versionName

private sealed interface UpState {
    data object Idle : UpState
    data object Checking : UpState
    data object Current : UpState
    data class Found(val r: DesktopUpdater.Release) : UpState
    data class Loading(val p: Float) : UpState
    data object Ready : UpState
    data class Failed(val msg: String) : UpState
}

@Composable
actual fun UpdateCheck(auto: Boolean) {
    if (DesktopInfo.jar == null) { if (!auto) Text("Update: nur in der installierten Version", color = MaterialTheme.colorScheme.onSurfaceVariant); return }
    val scope = rememberCoroutineScope()
    var st by remember { mutableStateOf<UpState>(UpState.Idle) }
    var readyVersion by remember { mutableStateOf("") }
    val check: () -> Unit = {
        st = UpState.Checking
        scope.launch {
            st = runCatching { DesktopUpdater.check() }.fold(
                { r -> if (r != null) UpState.Found(r) else if (auto) UpState.Idle else UpState.Current },
                { e -> if (auto) UpState.Idle else UpState.Failed(e.message ?: e.toString()) },
            )
        }
    }
    if (auto) {
        // PC: still im Hintergrund laden, dann unaufdringlich Neustart anbieten (alle 6 h erneut prüfen)
        LaunchedEffect(Unit) {
            while (true) {
                val r = runCatching { DesktopUpdater.check() }.getOrNull()
                if (r != null) {
                    if (runCatching { DesktopUpdater.download(r) {} }.isSuccess) { st = UpState.Ready; readyVersion = r.versionName; break }
                }
                kotlinx.coroutines.delay(6 * 3600_000L)
            }
        }
        if (st == UpState.Ready) Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomEnd) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.inverseSurface), shape = MaterialTheme.shapes.medium) {
                Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("PocketNote $readyVersion ist bereit", color = MaterialTheme.colorScheme.inverseOnSurface)
                    TextButton(onClick = { DesktopInfo.launch(DesktopInfo.updateJar); exitProcess(0) }) { Text("Jetzt neu starten", color = MaterialTheme.colorScheme.inversePrimary) }
                    TextButton(onClick = { st = UpState.Idle }) { Text("Später", color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.7f)) }
                }
            }
        }
        return
    }
    OutlinedButton(onClick = check, enabled = st !is UpState.Checking && st !is UpState.Loading) {
        Text(if (st is UpState.Checking) "Suche Update …" else "Nach Updates suchen")
    }
    val close = { st = UpState.Idle }
    when (val s = st) {
        is UpState.Found -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Update verfügbar") },
            text = { Text("Version ${s.r.versionName}${if (s.r.commit.isNotEmpty()) " (${s.r.commit})" else ""} ist verfügbar.") },
            confirmButton = {
                TextButton(onClick = {
                    st = UpState.Loading(0f)
                    scope.launch {
                        st = runCatching { DesktopUpdater.download(s.r) { p -> st = UpState.Loading(p) } }
                            .fold({ UpState.Ready }, { e -> UpState.Failed(e.message ?: e.toString()) })
                    }
                }) { Text("Herunterladen") }
            },
            dismissButton = { TextButton(onClick = close) { Text("Später") } },
        )
        is UpState.Loading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Update wird geladen") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { s.p }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("${(s.p * 100).toInt()} %", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {},
        )
        UpState.Ready -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Update bereit") },
            text = { Text("PocketNote jetzt neu starten?") },
            confirmButton = { TextButton(onClick = { DesktopInfo.launch(DesktopInfo.updateJar); exitProcess(0) }) { Text("Neu starten") } },
            dismissButton = { TextButton(onClick = close) { Text("Später") } },
        )
        UpState.Current -> AlertDialog(
            onDismissRequest = close, title = { Text("Kein Update") }, text = { Text("Die installierte Version ist aktuell.") },
            confirmButton = { TextButton(onClick = close) { Text("OK") } },
        )
        is UpState.Failed -> AlertDialog(
            onDismissRequest = close, title = { Text("Update fehlgeschlagen") }, text = { Text(s.msg) },
            confirmButton = { TextButton(onClick = close) { Text("OK") } },
        )
        else -> {}
    }
}
