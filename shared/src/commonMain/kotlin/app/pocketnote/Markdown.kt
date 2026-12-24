package app.pocketnote

/** Einfacher Markdown-Parser für die Leseansicht (Blöcke + Inline-Formatierung). */
object Markdown {
    sealed interface Block
    data class Heading(val level: Int, val text: String) : Block
    data class Para(val text: String) : Block
    data class ListItem(val text: String, val indent: Int, val ordered: String?, val check: Boolean?, val line: Int) : Block
    data class Quote(val text: String) : Block
    data class Code(val text: String) : Block
    data object Rule : Block
    /** Bild auf eigener Zeile: ![[name.png]], ![[name.png|300]] oder ![Text](pfad). */
    data class Image(val ref: String, val alt: String, val width: Int?) : Block

    private val wikiImg = Regex("^!\\[\\[([^\\]|]+)(?:\\|([^\\]]*))?]]$")
    private val mdImg = Regex("^!\\[([^\\]]*)]\\(<?([^)>]+?)>?(?:\\s+\"[^\"]*\")?\\)$")

    fun image(t: String): Image? {
        wikiImg.find(t)?.let { m -> val opt = m.groupValues[2].trim(); return Image(m.groupValues[1].trim(), if (opt.toIntOrNull() == null) opt else "", opt.toIntOrNull()) }
        mdImg.find(t)?.let { m -> return Image(m.groupValues[2].trim(), m.groupValues[1].trim(), null) }
        return null
    }

    /** Alle Bildverweise einer Seite. */
    fun images(src: String): List<Image> = src.lineSequence().mapNotNull { image(it.trim()) }.toList()

    private val heading = Regex("^(#{1,6})\\s+(.*)$")
    private val bullet = Regex("^(\\s*)([-*+])\\s+(\\[( |x|X)]\\s+)?(.*)$")
    private val ordered = Regex("^(\\s*)(\\d+)[.)]\\s+(.*)$")
    private val tagRe = Regex("(?<![\\w#&/])#([\\p{L}\\d_-]*\\p{L}[\\p{L}\\d_-]*)")

    fun parse(src: String): List<Block> {
        val out = mutableListOf<Block>()
        val lines = src.replace("\r\n", "\n").split('\n')
        var i = 0
        val para = StringBuilder()
        fun flush() { if (para.isNotEmpty()) { out += Para(para.toString().trim()); para.clear() } }
        while (i < lines.size) {
            val l = lines[i]
            val t = l.trim()
            when {
                t.startsWith("```") -> {
                    flush()
                    val code = StringBuilder(); i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) { code.append(lines[i]).append('\n'); i++ }
                    out += Code(code.toString().trimEnd('\n'))
                }
                t.isEmpty() -> flush()
                image(t) != null -> { flush(); out += image(t)!! }
                heading.matches(t) -> { flush(); val m = heading.find(t)!!; out += Heading(m.groupValues[1].length, m.groupValues[2]) }
                t == "---" || t == "***" || t == "___" -> { flush(); out += Rule }
                t.startsWith(">") -> {
                    flush()
                    val q = StringBuilder(t.removePrefix(">").trim())
                    while (i + 1 < lines.size && lines[i + 1].trim().startsWith(">")) { i++; q.append('\n').append(lines[i].trim().removePrefix(">").trim()) }
                    out += Quote(q.toString())
                }
                bullet.matches(l) -> {
                    flush(); val m = bullet.find(l)!!
                    val chk = m.groups[4]?.value?.let { it.equals("x", true) }
                    out += ListItem(m.groupValues[5], indentOf(m.groupValues[1]), null, chk, i)
                }
                ordered.matches(l) -> { flush(); val m = ordered.find(l)!!; out += ListItem(m.groupValues[3], indentOf(m.groupValues[1]), m.groupValues[2], null, i) }
                else -> { if (para.isNotEmpty()) para.append('\n'); para.append(t) }
            }
            i++
        }
        flush()
        return out
    }

    private fun indentOf(ws: String) = ws.replace("\t", "  ").length / 2

    /** Aufgabe in Zeile [line] abhaken / zurücksetzen. */
    fun toggleCheck(src: String, line: Int): String {
        val lines = src.split('\n').toMutableList()
        if (line !in lines.indices) return src
        val l = lines[line]
        lines[line] = when {
            Regex("\\[ ]").containsMatchIn(l) -> l.replaceFirst("[ ]", "[x]")
            Regex("\\[[xX]]").containsMatchIn(l) -> l.replaceFirst(Regex("\\[[xX]]"), "[ ]")
            else -> l
        }
        return lines.joinToString("\n")
    }

    fun tags(src: String): List<String> {
        // Codeblöcke und Überschriften-Rauten nicht als Tags zählen
        val noCode = src.replace(Regex("```[\\s\\S]*?```"), "").replace(Regex("`[^`]*`"), "")
        return tagRe.findAll(noCode).map { it.groupValues[1].lowercase() }.distinct().toList()
    }

    /** Inline-Elemente: **fett**, *kursiv*, ~~durch~~, `code`, [[Link]], [Text](url), #tag. */
    sealed interface Span
    data class Txt(val s: String, val bold: Boolean = false, val italic: Boolean = false, val strike: Boolean = false) : Span
    data class CodeSpan(val s: String) : Span
    data class WikiLink(val target: String, val label: String) : Span
    data class UrlLink(val label: String, val url: String) : Span
    data class TagSpan(val tag: String) : Span

    private val inline = Regex("\\[\\[([^\\]]+)]]|\\[([^\\]]+)]\\(([^)\\s]+)\\)|`([^`]+)`|\\*\\*(.+?)\\*\\*|__(.+?)__|~~(.+?)~~|(?<![\\w*])\\*(?![\\s*])(.+?)(?<![\\s*])\\*(?![\\w*])|(?<![\\w#&/])#([\\p{L}\\d_-]*\\p{L}[\\p{L}\\d_-]*)|(https?://[^\\s)]+)")

    fun spans(s: String, bold: Boolean = false, italic: Boolean = false, strike: Boolean = false): List<Span> {
        val out = mutableListOf<Span>()
        var pos = 0
        for (m in inline.findAll(s)) {
            if (m.range.first > pos) out += Txt(s.substring(pos, m.range.first), bold, italic, strike)
            val g = m.groups
            when {
                g[1] != null -> { val v = g[1]!!.value; out += WikiLink(v.substringBefore('|').trim(), v.substringAfter('|', v).trim()) }
                g[2] != null -> out += UrlLink(g[2]!!.value, g[3]!!.value)
                g[4] != null -> out += CodeSpan(g[4]!!.value)
                g[5] != null -> out += spans(g[5]!!.value, true, italic, strike)
                g[6] != null -> out += spans(g[6]!!.value, true, italic, strike)
                g[7] != null -> out += spans(g[7]!!.value, bold, italic, true)
                g[8] != null -> out += spans(g[8]!!.value, bold, true, strike)
                g[9] != null -> out += TagSpan(g[9]!!.value)
                g[10] != null -> out += UrlLink(g[10]!!.value, g[10]!!.value)
            }
            pos = m.range.last + 1
        }
        if (pos < s.length) out += Txt(s.substring(pos), bold, italic, strike)
        return out
    }

    /** Kurzer Textauszug ohne Markdown-Zeichen (Seitenliste, Suche). */
    fun preview(src: String, max: Int = 140): String =
        src.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("```") }
            .map { if (image(it) != null) "[Bild]" else it }.map { it.replace(Regex("^#{1,6}\\s+|^[-*+]\\s+(\\[[ xX]]\\s+)?|^>\\s*|^\\d+[.)]\\s+"), "").replace(Regex("\\*\\*|__|~~|`|\\[\\[|]]"), "") }
            .joinToString(" · ").take(max)
}
