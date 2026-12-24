package app.pocketnote

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.window.ComposeUIViewController
import app.pocketnote.data.Store
import app.pocketnote.data.ThemeMode
import app.pocketnote.platform.File
import app.pocketnote.ui.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSApplicationSupportDirectory
import platform.UIKit.UIViewController

private fun dir(kind: ULong): String =
    (NSSearchPathForDirectoriesInDomains(kind, NSUserDomainMask, true).firstOrNull() as? String) ?: "/tmp"

/** Zustand der App (einmal pro Prozess). Notizen liegen in "Dateien → Auf meinem iPhone → PocketNote → Notizen". */
private val appState: AppState by lazy {
    val docs = dir(NSDocumentDirectory)
    val store = Store(File(dir(NSApplicationSupportDirectory), "PocketNote"), File(docs, "Notizen"))
    AppState(store, CoroutineScope(SupervisorJob() + Dispatchers.Main), "iPhone", File(docs, "Export"))
}

/** Einstieg für Swift: `MainViewControllerKt.MainViewController()`. */
@Suppress("FunctionName", "unused")
fun MainViewController(): UIViewController = ComposeUIViewController {
    val a = appState
    val dark = when (a.settings.theme) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    DisposableEffect(Unit) { a.start(); onDispose { a.stop() } }
    AppTheme(dark = dark, style = a.settings.style) { Main(a) }
}

/** Von Swift aufrufen, wenn die App in den Vorder-/Hintergrund wechselt (Sync nur im Vordergrund). */
@Suppress("unused")
fun onAppActive(active: Boolean) { if (active) appState.start() else appState.stop() }
