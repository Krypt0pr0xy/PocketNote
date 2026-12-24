package app.pocketnote

import app.pocketnote.platform.*
import app.pocketnote.data.Item
import app.pocketnote.data.Kind
import app.pocketnote.data.Store
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StoreTest {
    private fun tmp() = Files.createTempDirectory("pnstore").toFile()

    @Test fun readableMarkdownLayout() {
        val d = tmp()
        val s = Store(d.pn())
        s.save(Item("nb", Kind.NOTEBOOK, title = "Projekte"))
        s.save(Item("p1", Kind.PAGE, parent = "nb", title = "Gartenhaus", body = "# Hallo\nText"))
        s.save(Item("p2", Kind.PAGE, parent = "p1", title = "Material/Liste"))
        val f = File(d, "Notizen/Projekte/Gartenhaus.md")
        assertTrue(f.exists())
        assertTrue(f.readText().contains("# Hallo\nText"))
        assertTrue(File(d, "Notizen/Projekte/Gartenhaus/Material_Liste.md").exists())
        // Umbenennen verschiebt Datei und Unterordner
        s.save(s.get("p1")!!.copy(title = "Schuppen"))
        assertFalse(f.exists())
        assertTrue(File(d, "Notizen/Projekte/Schuppen.md").exists())
        assertTrue(File(d, "Notizen/Projekte/Schuppen/Material_Liste.md").exists())
        // Neu laden ergibt denselben Stand
        val s2 = Store(d.pn())
        assertEquals("Schuppen", s2.get("p1")!!.title)
        assertEquals("p1", s2.get("p2")!!.parent)
        assertEquals(s.get("p1")!!.vv, s2.get("p1")!!.vv)
        // Löschen entfernt Dateien, Grabstein bleibt
        s2.saveAll(listOf(s2.get("p1")!!.copy(deleted = true), s2.get("p2")!!.copy(deleted = true)))
        assertFalse(File(d, "Notizen/Projekte/Schuppen.md").exists())
        assertTrue(Store(d.pn()).get("p1")!!.deleted)
    }

    @Test fun externalEdits() {
        val d = tmp()
        val s = Store(d.pn())
        s.save(Item("nb", Kind.NOTEBOOK, title = "Privat"))
        s.save(Item("p1", Kind.PAGE, parent = "nb", title = "Einkauf", body = "Milch"))
        val f = File(d, "Notizen/Privat/Einkauf.md")
        Thread.sleep(20)
        f.writeText(f.readText().replace("Milch", "Milch\nBrot")); f.setLastModified(System.currentTimeMillis() + 2000)
        File(d, "Notizen/Privat/Neu von Obsidian.md").writeText("# Idee\nvon aussen")
        File(d, "Notizen/Ordner von aussen").mkdirs()
        File(d, "Notizen/Ordner von aussen/Seite.md").writeText("x")
        val v0 = s.get("p1")!!.vv[s.device.id]!!
        assertTrue(s.rescan() >= 3)
        assertEquals("Milch\nBrot", s.get("p1")!!.body)
        assertTrue(s.get("p1")!!.vv[s.device.id]!! > v0, "externe Änderung wird synchronisiert")
        val neu = s.visible().firstOrNull { it.title == "Neu von Obsidian" }
        assertNotNull(neu); assertEquals("nb", neu.parent)
        assertTrue(File(d, "Notizen/Privat/Neu von Obsidian.md").readText().startsWith("---\nid: ${neu.id}"))
        assertNotNull(s.visible().firstOrNull { it.kind == Kind.NOTEBOOK && it.title == "Ordner von aussen" })
        assertEquals(0, s.rescan(), "zweiter Durchlauf ändert nichts")
        File(d, "Notizen/Privat/Einkauf.md").delete()
        s.rescan()
        assertTrue(s.get("p1")!!.deleted)
    }

    @Test fun migratesOldJsonStore() {
        val d = tmp()
        File(d, "items").mkdirs()
        File(d, "items/nb.json").writeText(app.pocketnote.data.JsonCfg.encodeToString(Item.serializer(), Item("nb", Kind.NOTEBOOK, title = "Alt", vv = mapOf("x" to 3))))
        File(d, "items/p.json").writeText(app.pocketnote.data.JsonCfg.encodeToString(Item.serializer(), Item("p", Kind.PAGE, parent = "nb", title = "Seite", body = "Inhalt", vv = mapOf("x" to 5))))
        val s = Store(d.pn())
        assertEquals("Inhalt", s.get("p")!!.body)
        assertEquals(mapOf("x" to 5L), s.get("p")!!.vv, "Version bleibt (kein neuer Sync-Konflikt)")
        assertTrue(File(d, "Notizen/Alt/Seite.md").exists())
        assertFalse(File(d, "items").exists())
    }

    @Test fun importFolderAndEditorLists() {
        val s = Store(tmp().pn())
        val a = AppState(s, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), "Test", s.dir)
        val n = a.importFiles(listOf(
            ImportFile(listOf("Vault", "Index.md"), "# Start"),
            ImportFile(listOf("Vault", "Projekte", "Haus.md"), "Text"),
            ImportFile(listOf("Vault", "Projekte.md"), "Übersicht"),
        ), folder = true)
        assertEquals(3, n)
        val nb = a.notebooks().first { it.title == "Vault" }
        val proj = a.children(nb.id).first { it.title == "Projekte" }
        assertEquals("Übersicht", proj.body)
        assertEquals("Haus", a.children(proj.id).single().title)

        val e = app.pocketnote.ui.EditorState("- [x] eins").apply { autoCorrect = false }
        e.onType(androidx.compose.ui.text.input.TextFieldValue("- [x] eins\n", androidx.compose.ui.text.TextRange(11)))
        assertEquals("- [x] eins\n- [ ] ", e.value.text)
        e.onType(androidx.compose.ui.text.input.TextFieldValue(e.value.text + "\n", androidx.compose.ui.text.TextRange(e.value.text.length + 1)))
        assertEquals("- [x] eins\n", e.value.text, "leerer Punkt + Enter beendet die Liste")
        val n2 = app.pocketnote.ui.EditorState("3. drei").apply { autoCorrect = false }
        n2.onType(androidx.compose.ui.text.input.TextFieldValue("3. drei\n", androidx.compose.ui.text.TextRange(8)))
        assertEquals("3. drei\n4. ", n2.value.text)
        e.undo(); assertTrue(e.value.text.isNotEmpty())
    }
}
