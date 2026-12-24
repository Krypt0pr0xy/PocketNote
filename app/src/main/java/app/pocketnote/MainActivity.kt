package app.pocketnote

import app.pocketnote.platform.pn
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.pocketnote.data.Store
import app.pocketnote.data.ThemeMode
import app.pocketnote.ui.AppTheme
import java.io.File

/** Hält AppState und Sync über Drehungen hinweg. */
class MainViewModel(app: android.app.Application) : androidx.lifecycle.AndroidViewModel(app) {
    private val wifi = app.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    // Ohne Multicast-Sperre verwerfen viele Handys Broadcasts im WLAN (Geräte würden sich nicht finden)
    private val mlock = wifi.createMulticastLock("pocketnote-sync").apply { setReferenceCounted(false) }
    // Notizen lesbar als Markdown unter Android/data/app.pocketnote/files/Notizen (per USB/Dateimanager erreichbar)
    val store = run {
        System.setProperty("pocketnote.deviceName", android.os.Build.MODEL)
        Store(File(app.filesDir, "notes").pn(), File(app.getExternalFilesDir(null) ?: app.filesDir, "Notizen").pn())
    }
    val state = AppState(
        store, viewModelScope, "Android",
        exportDir = (app.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: app.filesDir).pn(),
        onNetStart = { runCatching { mlock.acquire() } },
        onNetStop = { runCatching { if (mlock.isHeld) mlock.release() } },
    )

    override fun onCleared() { state.stop() }
}

class MainActivity : ComponentActivity() {
    private fun vm() = ViewModelProvider(this, ViewModelProvider.AndroidViewModelFactory.getInstance(application))[MainViewModel::class.java]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val a = vm().state
        setContent {
            val dark = when (a.settings.theme) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            AppTheme(dark = dark, style = a.settings.style) {
                Main(a)
                if (a.settings.autoUpdate) UpdateCheck(auto = true)   // neue Version auf GitHub? -> Dialog
            }
        }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    // Sync nur, solange die App sichtbar ist (kein Dauerbetrieb im Hintergrund)
    override fun onStart() { super.onStart(); vm().state.start() }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) vm().state.stop() }

    /** Geteilter Text -> neue Seite im aktuellen Notizbuch. */
    private fun handle(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: ""
        val a = vm().state
        val nb = a.notebookId ?: a.notebooks().firstOrNull()?.id ?: a.newNotebook("Notizen").id
        val p = a.newPage(nb, subject.ifBlank { text.lineSequence().first().take(60) })
        a.save(p.copy(body = text))
        a.editing = false
        intent.action = null
    }
}
