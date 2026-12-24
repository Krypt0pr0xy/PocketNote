package app.pocketnote.desktop

import app.pocketnote.platform.pn
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.pocketnote.AppState
import app.pocketnote.BackHolder
import app.pocketnote.DesktopInfo
import app.pocketnote.LocalBack
import app.pocketnote.Main
import app.pocketnote.UpdateCheck
import app.pocketnote.data.Store
import app.pocketnote.data.ThemeMode
import app.pocketnote.ui.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import javax.swing.JOptionPane
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    // Neuere Version über das Update in der App geladen? Dann diese starten.
    val self = DesktopInfo.jar
    val upd = DesktopInfo.updateJar
    if (self != null && self.canonicalPath != upd.canonicalPath && upd.exists()) {
        val v = DesktopInfo.readJarVersion(upd)
        if (v != null && (v.first > DesktopInfo.versionCode || (v.first == DesktopInfo.versionCode && v.second > DesktopInfo.buildId))) {
            runCatching { DesktopInfo.launch(upd, args); exitProcess(0) }
        }
    }
    // Nur eine Instanz pro Datenordner (der Sync-Port wäre sonst doppelt belegt)
    val lock = runCatching {
        FileChannel.open(File(DesktopInfo.dataDir, ".lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).tryLock()
    }.getOrNull()
    if (lock == null) {
        runCatching { JOptionPane.showMessageDialog(null, "PocketNote läuft bereits.", "PocketNote", JOptionPane.INFORMATION_MESSAGE) }
        exitProcess(0)
    }

    runCatching { javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName()) }  // Datei-Dialoge im Stil des Systems
    val store = Store(DesktopInfo.dataDir.pn(), DesktopInfo.notesDir.pn())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val state = AppState(store, scope, DesktopInfo.platform, DesktopInfo.exportDir.pn(), watchFiles = true)
    state.start()

    application {
        val back = remember { BackHolder() }
        Window(
            onCloseRequest = { state.stop(); exitApplication() },
            title = "PocketNote",
            icon = AppIcon,
            state = rememberWindowState(width = 1280.dp, height = 820.dp),
            onPreviewKeyEvent = { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { back.value?.invoke(); back.value != null } else false
            },
        ) {
            val dark = when (state.settings.theme) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            CompositionLocalProvider(LocalBack provides back) {
                AppTheme(dark = dark, style = state.settings.style) {
                    Main(state)
                    if (state.settings.autoUpdate) UpdateCheck(auto = true)
                }
            }
        }
    }
}
