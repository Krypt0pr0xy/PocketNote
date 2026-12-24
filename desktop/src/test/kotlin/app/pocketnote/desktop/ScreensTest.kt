package app.pocketnote.desktop

import app.pocketnote.platform.pn
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.pocketnote.AppState
import app.pocketnote.Main
import app.pocketnote.Tab
import app.pocketnote.data.Item
import app.pocketnote.data.Kind
import app.pocketnote.data.Store
import app.pocketnote.data.ThemeStyle
import app.pocketnote.ui.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import androidx.compose.foundation.layout.fillMaxSize

/** Rendert die Oberfläche ohne Bildschirm als PNG (build/screens). */
class ScreensTest {
    private val out = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }

    private fun shot(name: String, w: Int, h: Int, content: @Composable () -> Unit) {
        ImageComposeScene(w, h, Density(if (name.startsWith("phone")) 2.5f else 1.25f), content = content).use { s ->
            s.render(0); s.render(500_000_000); Thread.sleep(400); s.render(800_000_000)
            val img = s.render(1_000_000_000)
            File(out, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }

    private fun state(): AppState {
        val st = Store(Files.createTempDirectory("pnshot").toFile().pn())
        val a = AppState(st, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), "Linux", st.dir)
        val nb = a.newNotebook("Projekte", 1)
        val p = a.newPage(nb.id, "Gartenhaus")
        a.save(p.copy(body = "Planung für den **Frühling** – Umlaute äöü ÄÖÜ ß €. Siehe [[Erste Schritte]].\n\n## Aufgaben\n\n- [x] Masse nehmen\n- [ ] Holz bestellen #einkauf\n- [ ] Fundament\n  - Beton\n  - Schalung\n\n1. Erstens\n2. Zweitens\n\n```\nval x = 42\n```\n\n> Bewilligung bei der Gemeinde abklären\n\n" + "Langer Absatz mit viel Text, der umbrechen muss. ".repeat(12)))
        a.save(a.store.get(p.id)!!.copy(title = "Gartenhaus"))
        if (false) a.save(p.copy(body = "# Gartenhaus\n\nPlanung für den **Frühling**. Siehe [[Erste Schritte]].\n\n- [x] Masse nehmen\n- [ ] Holz bestellen #einkauf\n- [ ] Fundament\n\n> Bewilligung bei der Gemeinde abklären"))
        a.newPage(p.id, "Materialliste")
        a.newNotebook("Privat", 2)
        a.notebookId = nb.id
        a.pageId = p.id
        a.editing = false
        return a
    }

    @Test fun imagePage() {
        val a = state()
        val img = java.awt.image.BufferedImage(1200, 700, java.awt.image.BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            paint = java.awt.GradientPaint(0f, 0f, java.awt.Color(40, 90, 200), 1200f, 700f, java.awt.Color(240, 140, 60)); fillRect(0, 0, 1200, 700)
            color = java.awt.Color.WHITE; font = font.deriveFont(90f); drawString("Gartenhaus", 300, 380); dispose()
        }
        val bytes = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
        val n = a.store.addAttachment(bytes)!!
        val p = a.store.get(a.pageId!!)!!
        a.save(p.copy(body = "Skizze vom Platz:\n\n![[$n]]\n\nDanach Fundament."))
        shot("pc-image", 1600, 1000) { AppTheme(dark = false, style = ThemeStyle.KONTRAST) { Main(a) } }
        a.editing = true
        shot("phone-image-edit", 1000, 2100) { AppTheme(dark = false, style = ThemeStyle.KONTRAST) { Main(a) } }
    }

    @Test fun icon() {
        ImageComposeScene(512, 512, Density(1f)) {
            androidx.compose.foundation.Image(AppIcon, null, androidx.compose.ui.Modifier.fillMaxSize())
        }.use { s -> File(out, "icon.png").writeBytes(s.render().encodeToData(EncodedImageFormat.PNG)!!.bytes) }
    }

    @Test fun screens() {
        val a = state()
        for (style in ThemeStyle.entries) {
            shot("pc-${style.name.lowercase()}", 1600, 1000) { AppTheme(dark = style == ThemeStyle.TERMINAL, style = style) { Main(a) } }
        }
        shot("phone-page", 1000, 2100) { AppTheme(dark = false, style = ThemeStyle.KONTRAST) { Main(a) } }
        File(out, "seite.pdf").writeBytes(a.exportPdf(a.pageId!!))
        File(out, "notizbuch.pdf").writeBytes(a.exportPdf(a.notebookId!!))
        a.editing = true
        shot("pc-edit", 1600, 1000) { AppTheme(dark = false, style = ThemeStyle.KONTRAST) { Main(a) } }
        a.updateSettings(a.settings.copy(sidebarCollapsed = true, pagesCollapsed = true))
        shot("pc-collapsed", 1600, 1000) { AppTheme(dark = true, style = ThemeStyle.KONTRAST) { Main(a) } }
        a.updateSettings(a.settings.copy(sidebarCollapsed = false, pagesCollapsed = false))
        shot("phone-edit", 1000, 2100) { AppTheme(dark = true, style = ThemeStyle.MAGAZIN) { Main(a) } }
        a.editing = false; a.pageId = null
        shot("phone-pages", 1000, 2100) { AppTheme(dark = false, style = ThemeStyle.FEUILLETON) { Main(a) } }
        a.tab = Tab.SYNC
        shot("phone-sync", 1000, 2100) { AppTheme(dark = false, style = ThemeStyle.KONTRAST) { Main(a) } }
        a.tab = Tab.SEARCH
        shot("pc-search", 1600, 1000) { AppTheme(dark = false, style = ThemeStyle.KONTRAST) { Main(a) } }
        a.tab = Tab.SETTINGS
        shot("pc-settings", 1600, 1000) { AppTheme(dark = true, style = ThemeStyle.KONTRAST) { Main(a) } }
    }
}

