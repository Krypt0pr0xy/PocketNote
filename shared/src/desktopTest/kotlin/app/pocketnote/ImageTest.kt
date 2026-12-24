package app.pocketnote

import app.pocketnote.platform.*
import app.pocketnote.data.Item
import app.pocketnote.data.Kind
import app.pocketnote.data.Store
import app.pocketnote.export.PdfDoc
import app.pocketnote.sync.SyncService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageTest {
    private fun store() = Store(Files.createTempDirectory("pn").toFile().pn())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun png(w: Int = 40, h: Int = 30, c: Color = Color.ORANGE): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply { color = c; fillRect(0, 0, w, h); dispose() }
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    private fun waitFor(ms: Long = 8000, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(100) }
        return cond()
    }

    @Test fun parseImages() {
        assertEquals(Markdown.Image("bild-1.png", "", 300), Markdown.image("![[bild-1.png|300]]"))
        assertEquals(Markdown.Image("Anhänge/a b.png", "Haus", null), Markdown.image("![Haus](<Anhänge/a b.png>)"))
        assertNull(Markdown.image("Text ![[x.png]] mitten drin"))
        val blocks = Markdown.parse("Hallo\n![[bild-1.png]]\nWelt")
        assertTrue(blocks[1] is Markdown.Image)
        assertEquals("Hallo · [Bild] · Welt", Markdown.preview("Hallo\n![[bild-1.png]]\nWelt"))
    }

    @Test fun storeAttachmentsReadableAndValidated() {
        val s = store()
        val bytes = png()
        val name = s.addAttachment(bytes)!!
        assertTrue(Store.ATT_NAME.matches(name))
        assertTrue(File(s.notesDir.jvm(), "Anhänge/$name").readBytes().contentEquals(bytes), "Bild liegt lesbar im Notizordner")
        assertEquals(name, s.addAttachment(bytes), "gleiches Bild = gleicher Name, kein Duplikat")
        assertNotNull(s.attachment("Anhänge/$name"))
        assertNull(s.addAttachment("kein bild".toByteArray()))
        // Anhänge-Ordner wird kein Notizbuch
        s.rescan()
        assertTrue(s.visible().none { it.title == "Anhänge" })
        // Fremdes Gerät: falscher Name zum Inhalt / Pfad-Tricks werden abgelehnt
        val other = png(c = Color.BLUE)
        assertFalse(s.putAttachment(name.replace("png", "jpg"), other))
        assertFalse(s.putAttachment("../../evil.png", other))
        assertFalse(s.putAttachment("bild-0000000000000000.png", other))
    }

    @Test fun bigPhotosAreShrunk() {
        val big = png(4000, 3000)
        val p = prepareImage(big)!!
        val img = ImageIO.read(p.inputStream())
        assertEquals(2048, maxOf(img.width, img.height))
        val small = png()
        assertTrue(prepareImage(small)!!.contentEquals(small), "kleine Bilder unverändert")
    }

    @Test fun imagesSyncBetweenDevices(): Unit = runBlocking {
        val v = Store.newVault()
        val a = store().apply { setVault(v) }; val b = store().apply { setVault(v) }
        val sa = SyncService(a, scope, "Test"); val sb = SyncService(b, scope, "Test")
        sa.start(); sb.start()
        try {
            val n = a.addAttachment(png())!!
            a.save(Item("img1", Kind.PAGE, title = "Mit Bild", body = "![[$n]]"))
            a.updateSettings(a.settings.copy(manualPeers = listOf("127.0.0.1:${sb.status.value.tcpPort}")))
            sa.syncNow()
            assertTrue(waitFor { b.attachment(n) != null }, "Bild kommt auf B an")
            val n2 = b.addAttachment(png(c = Color.GREEN))!!
            sa.syncNow()
            assertTrue(waitFor { a.attachment(n2) != null }, "und zurück")
        } finally { sa.stop(); sb.stop() }
    }

    @Test fun pdfContainsImage() {
        val s = store()
        val n = s.addAttachment(png(400, 200))!!
        val doc = PdfDoc { ref -> s.attachment(ref)?.readBytes()?.let { jpegForPdf(it) } }
        doc.addPage("Bild", "Vorher\n![[$n]]\nNachher")
        val pdf = String(doc.bytes(), Charsets.ISO_8859_1)
        assertTrue(pdf.contains("/Subtype /Image") && pdf.contains("/Im0 Do"))
        File(System.getProperty("java.io.tmpdir"), "pn-bild.pdf").writeBytes(doc.bytes())
    }
}
