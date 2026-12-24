package app.pocketnote.ui

import app.pocketnote.platform.nowMs
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.pocketnote.ui.icons.FormatIndentDecrease
import app.pocketnote.ui.icons.Image
import app.pocketnote.ui.icons.FormatIndentIncrease
import app.pocketnote.ui.icons.CheckBox
import app.pocketnote.ui.icons.Code
import app.pocketnote.ui.icons.FormatBold
import app.pocketnote.ui.icons.FormatItalic
import app.pocketnote.ui.icons.FormatListBulleted
import app.pocketnote.ui.icons.FormatListNumbered
import app.pocketnote.ui.icons.FormatQuote
import app.pocketnote.ui.icons.FormatStrikethrough
import app.pocketnote.ui.icons.HorizontalRule
import app.pocketnote.ui.icons.Link
import app.pocketnote.ui.icons.Redo
import app.pocketnote.ui.icons.Title
import app.pocketnote.ui.icons.Undo

/**
 * Markdown im Editor sofort sichtbar formatieren (Überschriften gross, **fett** fett …),
 * die Markdown-Zeichen selbst bleiben stehen, aber blass. Text und Cursor-Positionen bleiben unverändert.
 */
class MarkdownHighlight(
    private val accent: Color, private val accent2: Color, private val faint: Color, private val codeBg: Color,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText = TransformedText(highlight(text.text), OffsetMapping.Identity)

    private val heading = Regex("^(#{1,6})(\\s+)(.*)$")
    private val list = Regex("^(\\s*)([-*+]|\\d+[.)])(\\s+)(\\[[ xX]]\\s+)?")
    private val inline = listOf(
        Regex("\\*\\*(.+?)\\*\\*") to "bold", Regex("__(.+?)__") to "bold",
        Regex("(?<![\\w*])\\*(?![\\s*])(.+?)(?<![\\s*])\\*(?![\\w*])") to "italic",
        Regex("~~(.+?)~~") to "strike", Regex("`([^`]+)`") to "code",
        Regex("\\[\\[([^\\]]+)]]") to "wiki", Regex("\\[([^\\]]+)]\\(([^)\\s]+)\\)") to "url",
        Regex("(?<![\\w#&/])#[\\p{L}\\d_-]*\\p{L}[\\p{L}\\d_-]*") to "tag", Regex("https?://[^\\s)]+") to "url",
    )

    fun highlight(s: String): AnnotatedString = buildAnnotatedString {
        append(s)
        var pos = 0
        var inCode = false
        for (line in s.split('\n')) {
            val start = pos; val end = pos + line.length
            pos = end + 1
            val t = line.trim()
            if (t.startsWith("```")) { addStyle(SpanStyle(color = faint, fontFamily = FontFamily.Monospace), start, end); inCode = !inCode; continue }
            if (inCode) { addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg), start, end); continue }
            heading.find(line)?.let { m ->
                val lvl = m.groupValues[1].length
                val size: TextUnit = when (lvl) { 1 -> 1.6.em; 2 -> 1.35.em; 3 -> 1.18.em; else -> 1.05.em }
                addStyle(SpanStyle(color = faint, fontSize = size), start, start + lvl + m.groupValues[2].length)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = size), start + lvl + m.groupValues[2].length, end)
                return@let
            }
            if (t == "---" || t == "***") { addStyle(SpanStyle(color = faint), start, end); continue }
            if (t.startsWith(">")) {
                val q = line.indexOf('>')
                addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold), start + q, start + q + 1)
                addStyle(SpanStyle(fontStyle = FontStyle.Italic, color = faint.copy(alpha = 1f)), start + q + 1, end)
            }
            list.find(line)?.let { m ->
                val mStart = start + m.groupValues[1].length
                addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold), mStart, mStart + m.groupValues[2].length)
                val box = m.groups[4]
                if (box != null) {
                    addStyle(SpanStyle(color = accent, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold), start + box.range.first, start + box.range.last + 1)
                    if (box.value.contains('x', true)) addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = faint), start + m.range.last + 1, end)
                }
            }
            for ((re, kind) in inline) for (m in re.findAll(line)) {
                val a = start + m.range.first; val b = start + m.range.last + 1
                when (kind) {
                    "bold" -> { addStyle(SpanStyle(fontWeight = FontWeight.Bold), a, b); addStyle(SpanStyle(color = faint), a, a + 2); addStyle(SpanStyle(color = faint), b - 2, b) }
                    "italic" -> { addStyle(SpanStyle(fontStyle = FontStyle.Italic), a, b); addStyle(SpanStyle(color = faint), a, a + 1); addStyle(SpanStyle(color = faint), b - 1, b) }
                    "strike" -> { addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), a, b); addStyle(SpanStyle(color = faint), a, a + 2); addStyle(SpanStyle(color = faint), b - 2, b) }
                    "code" -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg), a, b)
                    "wiki" -> { addStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold), a, b); addStyle(SpanStyle(color = faint), a, a + 2); addStyle(SpanStyle(color = faint), b - 2, b) }
                    "url" -> addStyle(SpanStyle(color = accent, textDecoration = TextDecoration.Underline), a, b)
                    "tag" -> addStyle(SpanStyle(color = accent2, fontWeight = FontWeight.Medium), a, b)
                }
            }
        }
    }
}

/** Text des Editors mit Verlauf für Rückgängig/Wiederholen und Markdown-Hilfen. */
class EditorState(initial: String) {
    var value by mutableStateOf(TextFieldValue(initial))
        private set
    private val undo = ArrayDeque<TextFieldValue>()
    private val redo = ArrayDeque<TextFieldValue>()
    private var lastPush = 0L
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    /** Autokorrektur an/aus (Einstellungen). */
    var autoCorrect = true
    private var lastFix: AutoCorrect.Fix? = null
    private val ignored = mutableSetOf<String>()
    /** PC: Bild aus der Zwischenablage einfügen (Strg+V). */
    var onPasteImage: ((ByteArray) -> Unit)? = null

    private fun push(force: Boolean) {
        val now = nowMs()
        if (force || now - lastPush > 900 || undo.isEmpty()) {
            undo.addLast(value); if (undo.size > 300) undo.removeFirst()
            lastPush = now
        }
        redo.clear(); canUndo = true; canRedo = false
    }

    /** Ersetzt den Text von aussen (z. B. Sync), ohne Verlauf. */
    fun reset(text: String) {
        value = TextFieldValue(text, TextRange(minOf(value.selection.end, text.length)))
    }

    /** Änderung durch Tippen; setzt Listen bei Enter automatisch fort. */
    fun onType(n: TextFieldValue) {
        if (n.text == value.text) { value = n; return }
        val fix = lastFix; lastFix = null
        // Rücktaste direkt nach einer Korrektur: Korrektur rückgängig machen und Wort merken
        if (fix != null && value == fix.value && n.text.length == value.text.length - 1 && n.selection.collapsed && n.selection.start == value.selection.start - 1) {
            push(true); ignored += fix.word; value = fix.undo; return
        }
        push(force = n.text.length - value.text.length > 1 || value.text.length - n.text.length > 1)
        val old = value
        val fix2 = if (autoCorrect) AutoCorrect.check(old, n, ignored) else null
        var v = continueList(old, n)
        if (fix2 != null) {
            push(true)
            if (v === n) { v = fix2.value; lastFix = fix2 }
            else {
                // Enter in einer Liste: erst korrigieren, dann Liste fortsetzen
                val fc = fix2.value.selection.start
                v = continueList(TextFieldValue(fix2.value.text.removeRange(fc - 1, fc), TextRange(fc - 1)), fix2.value)
            }
        }
        value = v
    }

    fun apply(n: TextFieldValue) { if (n.text != value.text || n.selection != value.selection) { push(true); value = n } }

    fun undo() { val p = undo.removeLastOrNull() ?: return; redo.addLast(value); value = p; canUndo = undo.isNotEmpty(); canRedo = true }
    fun redo() { val p = redo.removeLastOrNull() ?: return; undo.addLast(value); value = p; canRedo = redo.isNotEmpty(); canUndo = true }

    fun wrap(l: String, r: String = l) = apply(Md.wrap(value, l, r))
    fun prefix(p: String) = apply(Md.togglePrefix(value, p))
    fun insert(s: String) = apply(Md.insert(value, s))
    /** Listenpunkt einrücken (Tab) bzw. ausrücken (Shift+Tab); macht aus normalem Text einen Listenpunkt. */
    fun indent(out: Boolean) = apply(Md.indent(value, out))

    /** Auf eigener Zeile einfügen (z. B. Bild). */
    fun insertBlock(s: String) {
        val v = value; val a = v.selection.min; val b = v.selection.max
        val pre = if (a > 0 && v.text[a - 1] != '\n') "\n" else ""
        val post = if (b < v.text.length && v.text[b] == '\n') "" else "\n"
        val t = v.text.substring(0, a) + pre + s + post + v.text.substring(b)
        apply(TextFieldValue(t, TextRange(a + pre.length + s.length + post.length)))
    }

    /** Teil nach "[[" vor dem Cursor (für Link-Vorschläge), sonst null. */
    fun linkQuery(): String? {
        val c = value.selection.start
        if (value.selection.length > 0) return null
        val before = value.text.substring(0, c)
        val i = before.lastIndexOf("[[")
        if (i < 0) return null
        val q = before.substring(i + 2)
        if (q.contains("]]") || q.contains('\n') || q.length > 60) return null
        return q
    }

    fun completeLink(title: String) {
        val c = value.selection.start
        val i = value.text.substring(0, c).lastIndexOf("[[")
        if (i < 0) return
        val after = value.text.substring(c)
        val rest = if (after.startsWith("]]")) after.substring(2) else after
        val t = value.text.substring(0, i) + "[[" + title + "]]" + rest
        apply(TextFieldValue(t, TextRange(i + title.length + 4)))
    }

    private fun continueList(old: TextFieldValue, n: TextFieldValue): TextFieldValue {
        // genau ein Zeilenumbruch an der Cursorposition eingefügt?
        if (n.text.length != old.text.length + 1 || n.selection.start == 0) return n
        val c = n.selection.start
        if (n.text[c - 1] != '\n' || old.text.substring(0, c - 1) != n.text.substring(0, c - 1)) return n
        val lineStart = n.text.lastIndexOf('\n', c - 2) + 1
        val prev = n.text.substring(lineStart, c - 1)
        val m = Regex("^(\\s*)([-*+] \\[[ xX]] |[-*+] |(\\d+)([.)]) |> )").find(prev) ?: return n
        val marker = m.value
        if (prev.trim() == marker.trim()) {
            // leerer Listenpunkt + Enter: Liste beenden
            val t = n.text.substring(0, lineStart) + n.text.substring(c)
            return TextFieldValue(t, TextRange(lineStart))
        }
        val next = when {
            m.groups[3] != null -> m.groupValues[1] + ((m.groupValues[3].toIntOrNull() ?: 1) + 1) + m.groupValues[4] + " "
            marker.contains("[") -> m.groupValues[1] + marker.trim().substring(0, 1) + " [ ] "
            else -> marker
        }
        val t = n.text.substring(0, c) + next + n.text.substring(c)
        return TextFieldValue(t, TextRange(c + next.length))
    }

    /** Tastenkürzel (PC): Strg+B/I/K/Z/Y, Strg+1..3, Tab/Shift+Tab für Listen ein-/ausrücken. */
    fun onKey(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        val ctrl = e.isCtrlPressed || e.isMetaPressed
        if (ctrl) when (e.key) {
            Key.B -> { wrap("**"); return true }
            Key.I -> { wrap("*"); return true }
            Key.K -> { wrap("[[", "]]"); return true }
            Key.D -> { wrap("~~"); return true }
            Key.Z -> { if (e.isShiftPressed) redo() else undo(); return true }
            Key.Y -> { redo(); return true }
            Key.V -> { val cb = onPasteImage; val img = if (cb != null && !e.isShiftPressed) app.pocketnote.clipboardImage() else null; if (img != null) { cb!!(img); return true } }
            Key.One -> { prefix("# "); return true }
            Key.Two -> { prefix("## "); return true }
            Key.Three -> { prefix("### "); return true }
            Key.L -> { prefix("- [ ] "); return true }
            else -> {}
        }
        if (e.key == Key.Tab) { indent(e.isShiftPressed); return true }
        return false
    }
}

/** Reine Textoperationen für Markdown. */
object Md {
    fun wrap(v: TextFieldValue, l: String, r: String = l): TextFieldValue {
        val s = v.selection.min; val e = v.selection.max
        val sel = v.text.substring(s, e)
        // schon formatiert -> Formatierung entfernen
        if (s >= l.length && e + r.length <= v.text.length && v.text.substring(s - l.length, s) == l && v.text.substring(e, e + r.length) == r) {
            val t = v.text.substring(0, s - l.length) + sel + v.text.substring(e + r.length)
            return TextFieldValue(t, TextRange(s - l.length, e - l.length))
        }
        val t = v.text.substring(0, s) + l + sel + r + v.text.substring(e)
        return TextFieldValue(t, if (s == e) TextRange(s + l.length) else TextRange(s + l.length, e + l.length))
    }

    fun insert(v: TextFieldValue, s: String): TextFieldValue {
        val a = v.selection.min; val b = v.selection.max
        return TextFieldValue(v.text.substring(0, a) + s + v.text.substring(b), TextRange(a + s.length))
    }

    private val listRe = Regex("^\\s*([-*+] \\[[ xX]] |[-*+] |\\d+[.)] )")

    fun indent(v: TextFieldValue, out: Boolean): TextFieldValue {
        val text = v.text
        val selMax = if (!v.selection.collapsed && v.selection.max > 0 && text[v.selection.max - 1] == '\n') v.selection.max - 1 else v.selection.max
        val a = text.lastIndexOf('\n', (v.selection.min - 1).coerceAtLeast(0)).let { if (v.selection.min == 0) 0 else it + 1 }
        val bEnd = text.indexOf('\n', selMax.coerceAtLeast(a)).let { if (it < 0) text.length else it }
        if (AutoCorrect.inCode(text, a)) {
            // im Codeblock: 4 Leerzeichen
            if (!out && v.selection.collapsed) return insert(v, "    ")
            val lines = text.substring(a, bEnd).split('\n')
            val o = lines.joinToString("\n") { if (out) it.removePrefix(it.take(4).takeWhile { c -> c == ' ' }) else "    $it" }
            return TextFieldValue(text.substring(0, a) + o + text.substring(bEnd), TextRange(a, a + o.length))
        }
        val lines = text.substring(a, bEnd).split('\n')
        val multi = lines.size > 1
        val res = lines.map { l ->
            val m = listRe.find(l)
            when {
                multi && l.isBlank() -> l
                !out && m != null -> "  $l"
                !out && l.isBlank() -> "- "
                !out && Regex("^\\s*(#{1,6} |> |```|---)").containsMatchIn(l) -> l
                !out -> l.takeWhile { it == ' ' } + "- " + l.trimStart(' ')
                l.startsWith("\t") -> l.substring(1)
                l.startsWith("  ") -> l.substring(2)
                l.startsWith(" ") -> l.substring(1)
                m != null -> l.substring(m.value.length)
                else -> l
            }
        }
        val o = res.joinToString("\n")
        val t = text.substring(0, a) + o + text.substring(bEnd)
        return if (v.selection.collapsed && !multi) {
            val d = o.length - (bEnd - a)
            val prefixEnd = a + (listRe.find(o)?.value?.length ?: 0)
            TextFieldValue(t, TextRange((v.selection.start + d).coerceIn(prefixEnd.coerceAtMost(a + o.length), a + o.length)))
        } else TextFieldValue(t, TextRange(a, a + o.length))
    }

    private val anyPrefix = Regex("^(#{1,6} |[-*+] \\[[ xX]] |[-*+] |\\d+[.)] |> )")

    /** Präfix für alle markierten Zeilen setzen, ersetzen oder (wenn schon da) entfernen. */
    fun togglePrefix(v: TextFieldValue, p: String): TextFieldValue {
        val text = v.text
        val a = text.lastIndexOf('\n', (v.selection.min - 1).coerceAtLeast(0)).let { if (v.selection.min == 0) 0 else it + 1 }
        val bEnd = text.indexOf('\n', v.selection.max).let { if (it < 0) text.length else it }
        val lines = text.substring(a, bEnd).split('\n')
        val allHave = lines.all { it.trimStart().startsWith(p) }
        var n = 0
        val out = lines.map { line ->
            val ind = line.takeWhile { it == ' ' }
            val rest = line.substring(ind.length)
            val cur = anyPrefix.find(rest)?.value
            when {
                allHave -> ind + rest.removePrefix(p)
                cur != null -> ind + (if (p == "1. ") "${++n}. " else p) + rest.removePrefix(cur)
                else -> ind + (if (p == "1. ") "${++n}. " else p) + rest
            }
        }.joinToString("\n")
        val t = text.substring(0, a) + out + text.substring(bEnd)
        val delta = out.length - (bEnd - a)
        return TextFieldValue(t, if (v.selection.collapsed) TextRange((v.selection.start + delta).coerceIn(a, a + out.length)) else TextRange(a, a + out.length))
    }
}

/** Formatierungsleiste. */
@Composable
fun EditorToolbar(st: EditorState, modifier: Modifier = Modifier, onImage: (() -> Unit)? = null) {
    var headMenu by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TbIcon(Icons.AutoMirrored.Rounded.Undo, "Rückgängig (Strg+Z)", st.canUndo) { st.undo() }
        TbIcon(Icons.AutoMirrored.Rounded.Redo, "Wiederholen (Strg+Y)", st.canRedo) { st.redo() }
        TbSep()
        if (onImage != null) { TbIcon(Icons.Rounded.Image, "Bild einfügen (oder Strg+V)") { onImage() }; TbSep() }
        Box {
            TbIcon(Icons.Rounded.Title, "Überschrift (Strg+1/2/3)") { headMenu = true }
            DropdownMenu(headMenu, { headMenu = false }) {
                for ((p, l) in listOf("# " to "Überschrift 1", "## " to "Überschrift 2", "### " to "Überschrift 3")) {
                    DropdownMenuItem({ Text(l, fontWeight = FontWeight.Bold, fontSize = MaterialTheme.typography.bodyLarge.fontSize * (1.4f - p.length * 0.1f)) }, { headMenu = false; st.prefix(p) })
                }
            }
        }
        TbIcon(Icons.Rounded.FormatBold, "Fett (Strg+B)") { st.wrap("**") }
        TbIcon(Icons.Rounded.FormatItalic, "Kursiv (Strg+I)") { st.wrap("*") }
        TbIcon(Icons.Rounded.FormatStrikethrough, "Durchgestrichen (Strg+D)") { st.wrap("~~") }
        TbSep()
        TbIcon(Icons.AutoMirrored.Rounded.FormatListBulleted, "Aufzählung") { st.prefix("- ") }
        TbIcon(Icons.Rounded.FormatListNumbered, "Nummerierte Liste") { st.prefix("1. ") }
        TbIcon(Icons.Rounded.CheckBox, "Aufgabe (Strg+L)") { st.prefix("- [ ] ") }
        TbIcon(Icons.Rounded.FormatIndentDecrease, "Ausrücken (Shift+Tab)") { st.indent(true) }
        TbIcon(Icons.Rounded.FormatIndentIncrease, "Einrücken (Tab)") { st.indent(false) }
        TbSep()
        TbIcon(Icons.Rounded.Link, "Link auf Seite (Strg+K)") { st.wrap("[[", "]]") }
        TbIcon(Icons.Rounded.FormatQuote, "Zitat") { st.prefix("> ") }
        TbIcon(Icons.Rounded.Code, "Code") { if (st.value.selection.collapsed || !st.value.text.substring(st.value.selection.min, st.value.selection.max).contains('\n')) st.wrap("`") else st.wrap("```\n", "\n```") }
        TbIcon(Icons.Rounded.HorizontalRule, "Trennlinie") { st.insert("\n---\n") }
    }
}

@Composable
private fun TbIcon(icon: ImageVector, desc: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
        Icon(icon, desc, Modifier.size(20.dp), tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f))
    }
}

@Composable
private fun TbSep() { VerticalDivider(Modifier.height(22.dp).padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.outlineVariant) }

/** Vorschläge beim Tippen von [[ … */
@Composable
fun LinkSuggestions(query: String, titles: List<String>, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val q = query.trim().lowercase()
    val hits = titles.filter { it.isNotBlank() && (q.isEmpty() || it.lowercase().contains(q)) }.sortedBy { !it.lowercase().startsWith(q) }.take(8)
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().background(cs.surfaceContainerHigh).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Link:", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        for (t in hits) Chip(t, false) { onPick(t) }
        if (q.isNotEmpty() && hits.none { it.equals(query.trim(), true) }) Chip("+ Neue Seite „${query.trim()}“", true) { onPick(query.trim()) }
        if (hits.isEmpty() && q.isEmpty()) Text("Seitentitel tippen …", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun Chip(t: String, accent: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Text(
        t, Modifier.clickable(onClick = onClick).background(if (accent) cs.primary.copy(alpha = 0.14f) else cs.surface, MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 6.dp),
        color = if (accent) cs.primary else cs.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}
