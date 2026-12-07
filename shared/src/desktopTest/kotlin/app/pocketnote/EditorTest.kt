package app.pocketnote

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.pocketnote.ui.EditorState
import app.pocketnote.ui.Md
import kotlin.test.Test
import kotlin.test.assertEquals

class EditorTest {
    /** Tippt [s] Zeichen für Zeichen in den Editor. */
    private fun EditorState.type(s: String) {
        for (ch in s) {
            val v = value
            val t = v.text.substring(0, v.selection.start) + ch + v.text.substring(v.selection.end)
            onType(TextFieldValue(t, TextRange(v.selection.start + 1)))
        }
    }
    private fun EditorState.backspace() {
        val v = value; val c = v.selection.start
        onType(TextFieldValue(v.text.removeRange(c - 1, c), TextRange(c - 1)))
    }
    private fun typed(s: String) = EditorState("").apply { type(s) }.value.text

    @Test fun autocorrectWords() {
        assertEquals("Das ist nicht gut. ", typed("das ist nciht gut. "))
        assertEquals("Hallo Welt ", typed("HAllo Welt "))
        assertEquals("Ich und du ", typed("ihc udn du "))
        assertEquals("Er kommt z.B. morgen ", typed("er kommt z.B. morgen "))
        assertEquals("A → B ", typed("A -> B "))
        assertEquals("Warte… ", typed("Warte... "))
        assertEquals("Eins – zwei ", typed("eins - zwei "))
        assertEquals("- Milch\n- Brot ", typed("- milch\nbrot "))
    }

    @Test fun autocorrectSkipsCodeLinksUrls() {
        assertEquals("`nciht `", typed("`nciht `"))
        assertEquals("```\nnciht \n", typed("```\nnciht \n"))
        assertEquals("Siehe [[nciht ", typed("siehe [[nciht "))
        assertEquals("Auf https://nciht.ch ", typed("auf https://nciht.ch "))
        assertEquals("Tag #nciht ", typed("tag #nciht "))
        assertEquals("Das iPhone ", typed("das iPhone "))
    }

    @Test fun backspaceRevertsCorrection() {
        val e = EditorState("")
        e.type("Ich nciht ")
        assertEquals("Ich nicht ", e.value.text)
        e.backspace()
        assertEquals("Ich nciht", e.value.text)
        e.type(" ")
        assertEquals("Ich nciht ", e.value.text, "einmal abgelehnt: nicht erneut korrigieren")
    }

    @Test fun autocorrectOff() {
        val e = EditorState("").apply { autoCorrect = false }
        e.type("das ist nciht ")
        assertEquals("das ist nciht ", e.value.text)
    }

    @Test fun tabIndentsBullets() {
        fun v(t: String, c: Int = t.length) = TextFieldValue(t, TextRange(c))
        assertEquals("  - Punkt", Md.indent(v("- Punkt"), false).text)
        assertEquals("- Punkt", Md.indent(v("  - Punkt"), true).text)
        assertEquals("Punkt", Md.indent(v("- Punkt"), true).text, "Shift+Tab auf oberster Ebene entfernt den Punkt")
        assertEquals("- Text", Md.indent(v("Text"), false).text, "Tab macht aus Text einen Listenpunkt")
        assertEquals("- ", Md.indent(v(""), false).text)
        assertEquals("# Titel", Md.indent(v("# Titel"), false).text)
        val multi = TextFieldValue("- a\n- b\nc", TextRange(0, 9))
        assertEquals("  - a\n  - b\n- c", Md.indent(multi, false).text)
        val r = Md.indent(v("a\n- b", 5), false)
        assertEquals("a\n  - b", r.text); assertEquals(7, r.selection.start)
        val e = EditorState("- eins\n")
        e.apply(TextFieldValue("- eins\n", TextRange(7))); e.indent(false); e.type("zwei ")
        assertEquals("- eins\n- Zwei ", e.value.text)
    }
}
