package app.pocketnote.export

import app.pocketnote.Markdown
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Kleiner PDF-Erzeuger für Seiten (A4, Standardschriften Helvetica/Courier, WinAnsi für Umlaute).
 * Kein Fremdcode, läuft auf Android und PC gleich.
 */
class PdfDoc(private val loadImage: (String) -> app.pocketnote.PdfImage? = { null }) {
    private enum class F(val res: String, val base: String) {
        REG("F1", "Helvetica"), BOLD("F2", "Helvetica-Bold"), IT("F3", "Helvetica-Oblique"), BOLDIT("F4", "Helvetica-BoldOblique"), MONO("F5", "Courier")
    }

    private class Run(val text: String, val font: F, val color: Triple<Float, Float, Float>)

    private val pageW = 595f; private val pageH = 842f
    private val ml = 56f; private val mr = 56f; private val mt = 60f; private val mb = 60f
    private val pages = mutableListOf<StringBuilder>()
    private val images = mutableListOf<app.pocketnote.PdfImage>()
    private val imageIds = HashMap<String, Int>()
    private var cur = StringBuilder()
    private var y = 0f
    private val cp1252: Charset = Charset.forName("windows-1252")

    private val black = Triple(0.1f, 0.1f, 0.12f)
    private val gray = Triple(0.42f, 0.42f, 0.45f)
    private val blue = Triple(0.09f, 0.22f, 0.79f)
    private val accent = Triple(0.85f, 0.28f, 0.12f)

    init { newPage() }

    private fun newPage() { cur = StringBuilder(); pages += cur; y = pageH - mt }

    private fun need(h: Float) { if (y - h < mb) newPage() }

    private fun width(s: String, f: F, size: Float): Float {
        if (f == F.MONO) return s.length * 0.6f * size
        val table = if (f == F.BOLD || f == F.BOLDIT) PdfMetrics.helveticaBold else PdfMetrics.helvetica
        var w = 0
        for (b in s.toByteArray(cp1252)) { val c = b.toInt() and 0xff; w += if (c in 32..255) table[c - 32].takeIf { it > 0 } ?: 556 else 556 }
        return w * size / 1000f
    }

    private fun esc(s: String): String {
        val sb = StringBuilder()
        for (b in s.toByteArray(cp1252)) {
            val c = b.toInt() and 0xff
            when {
                c == '('.code || c == ')'.code || c == '\\'.code -> sb.append('\\').append(c.toChar())
                c < 32 || c > 126 -> sb.append('\\').append(Integer.toOctalString(c).padStart(3, '0'))
                else -> sb.append(c.toChar())
            }
        }
        return sb.toString()
    }

    private fun text(x: Float, y: Float, s: String, f: F, size: Float, c: Triple<Float, Float, Float>) {
        cur.append("BT ${c.first} ${c.second} ${c.third} rg /${f.res} $size Tf ${fmt(x)} ${fmt(y)} Td (${esc(s)}) Tj ET\n")
    }

    private fun fmt(v: Float) = String.format(Locale.US, "%.2f", v)

    private fun rect(x: Float, y: Float, w: Float, h: Float, c: Triple<Float, Float, Float>, fill: Boolean = true) {
        cur.append(if (fill) "${c.first} ${c.second} ${c.third} rg ${fmt(x)} ${fmt(y)} ${fmt(w)} ${fmt(h)} re f\n" else "${c.first} ${c.second} ${c.third} RG 0.8 w ${fmt(x)} ${fmt(y)} ${fmt(w)} ${fmt(h)} re S\n")
    }

    private fun line(x1: Float, y1: Float, x2: Float, y2: Float, c: Triple<Float, Float, Float>, w: Float = 0.6f) {
        cur.append("${c.first} ${c.second} ${c.third} RG $w w ${fmt(x1)} ${fmt(y1)} m ${fmt(x2)} ${fmt(y2)} l S\n")
    }

    /** Läufe mit Zeilenumbruch setzen. */
    private fun flow(runs: List<Run>, x0: Float, maxW: Float, size: Float, lead: Float = size * 1.45f) {
        // in Wörter (inkl. folgendem Leerzeichen) zerlegen
        data class W(val t: String, val f: F, val c: Triple<Float, Float, Float>)
        val words = mutableListOf<W>()
        for (r in runs) Regex("\\S+\\s*|\\s+").findAll(r.text.replace('\n', ' ')).forEach { words += W(it.value, r.font, r.color) }
        var line = mutableListOf<W>(); var lw = 0f
        fun emit() {
            if (line.isEmpty()) return
            need(lead)
            var x = x0
            for (w in line) { text(x, y - size, w.t, w.f, size, w.c); x += width(w.t, w.f, size) }
            y -= lead; line = mutableListOf(); lw = 0f
        }
        for (w in words) {
            val ww = width(w.t, w.f, size)
            if (lw + width(w.t.trimEnd(), w.f, size) > maxW && line.isNotEmpty()) emit()
            if (ww > maxW) {  // überlanges Wort hart umbrechen
                var rest = w.t
                while (width(rest, w.f, size) > maxW) {
                    var n = rest.length
                    while (n > 1 && width(rest.substring(0, n), w.f, size) > maxW) n--
                    line += W(rest.substring(0, n), w.f, w.c); emit(); rest = rest.substring(n)
                }
                line += W(rest, w.f, w.c); lw = width(rest, w.f, size); continue
            }
            line += w; lw += ww
        }
        emit()
    }

    private fun runs(s: String, base: F = F.REG, color: Triple<Float, Float, Float> = black): List<Run> = Markdown.spans(s).map { sp ->
        when (sp) {
            is Markdown.Txt -> Run(sp.s, font(sp.bold || base == F.BOLD || base == F.BOLDIT, sp.italic || base == F.IT || base == F.BOLDIT), color)
            is Markdown.CodeSpan -> Run(sp.s, F.MONO, color)
            is Markdown.WikiLink -> Run(sp.label, font(true, base == F.IT), blue)
            is Markdown.UrlLink -> Run(if (sp.label == sp.url) sp.url else "${sp.label} (${sp.url})", base, blue)
            is Markdown.TagSpan -> Run("#" + sp.tag, base, accent)
        }
    }

    private fun font(bold: Boolean, it: Boolean) = when { bold && it -> F.BOLDIT; bold -> F.BOLD; it -> F.IT; else -> F.REG }

    /** Eine Seite (Titel + Markdown) anhängen; [newPage]: auf neuer PDF-Seite beginnen. */
    fun addPage(title: String, body: String, meta: String = "", startOnNewPage: Boolean = false) {
        if (startOnNewPage && y < pageH - mt - 1) newPage()
        val w = pageW - ml - mr
        flow(listOf(Run(title.ifBlank { "Ohne Titel" }, F.BOLD, black)), ml, w, 22f, 28f)
        if (meta.isNotEmpty()) flow(listOf(Run(meta, F.REG, gray)), ml, w, 9f)
        y -= 8f
        for (b in Markdown.parse(body)) when (b) {
            is Markdown.Heading -> {
                val size = when (b.level) { 1 -> 17f; 2 -> 14.5f; 3 -> 12.5f; else -> 11.5f }
                y -= size * 0.5f; need(size * 3)
                flow(runs(b.text, F.BOLD), ml, w, size)
                y -= 2f
            }
            is Markdown.Para -> { flow(runs(b.text), ml, w, 11f); y -= 5f }
            is Markdown.ListItem -> {
                val x = ml + b.indent * 16f
                need(16f)
                when {
                    b.check != null -> {
                        rect(x + 1f, y - 10.5f, 8.5f, 8.5f, gray, fill = false)
                        if (b.check) { line(x + 2.6f, y - 6.2f, x + 4.8f, y - 8.8f, blue, 1.3f); line(x + 4.8f, y - 8.8f, x + 8.6f, y - 3.2f, blue, 1.3f) }
                    }
                    b.ordered != null -> text(x, y - 11f, "${b.ordered}.", F.REG, 11f, blue)
                    else -> text(x + 2f, y - 11f, "•", F.BOLD, 11f, blue)
                }
                flow(runs(b.text, color = if (b.check == true) gray else black), x + 16f, w - (x - ml) - 16f, 11f)
                y -= 1f
            }
            is Markdown.Quote -> {
                val top = y
                flow(runs(b.text, F.IT, gray), ml + 12f, w - 12f, 11f)
                line(ml + 2f, top, ml + 2f, y + 3f, blue, 2f)
                y -= 5f
            }
            is Markdown.Code -> {
                val lines = b.text.split('\n').flatMap { l -> if (l.isEmpty()) listOf("") else l.chunked(((w - 16f) / (0.6f * 9.5f)).toInt().coerceAtLeast(10)) }
                for (l in lines) {
                    need(13f)
                    rect(ml, y - 13f, w, 13f, Triple(0.95f, 0.95f, 0.96f))
                    text(ml + 8f, y - 10f, l, F.MONO, 9.5f, black)
                    y -= 13f
                }
                y -= 6f
            }
            Markdown.Rule -> { need(12f); line(ml, y - 6f, ml + w, y - 6f, gray); y -= 12f }
            is Markdown.Image -> {
                val idx = imageIds[b.ref] ?: loadImage(b.ref)?.let { images += it; (images.size - 1).also { i -> imageIds[b.ref] = i } }
                if (idx == null) { flow(listOf(Run("[Bild: ${b.alt.ifEmpty { b.ref }}]", F.IT, gray)), ml, w, 10f); continue }
                val im = images[idx]
                // Grösse: höchstens Seitenbreite / ¾ Seitenhöhe, kleine Bilder nicht vergrössern (96 dpi → pt)
                var dw = minOf(w, (b.width?.toFloat() ?: (im.width * 0.75f)))
                var dh = dw * im.height / im.width
                val maxH = (pageH - mt - mb) * 0.75f
                if (dh > maxH) { dh = maxH; dw = dh * im.width / im.height }
                need(dh + 8f)
                cur.append("q ${fmt(dw)} 0 0 ${fmt(dh)} ${fmt(ml)} ${fmt(y - dh)} cm /Im$idx Do Q\n")
                y -= dh + 8f
            }
        }
    }

    fun bytes(): ByteArray {
        val out = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun w(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun obj(n: Int, body: String) { offsets += out.size(); w("$n 0 obj\n$body\nendobj\n") }
        w("%PDF-1.4\n%âãÏÓ\n")
        val fontBase = 3
        val imgBase = fontBase + F.entries.size
        val pageBase = imgBase + images.size
        val total = pages.size
        obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
        obj(2, "<< /Type /Pages /Count $total /Kids [${(0 until total).joinToString(" ") { "${pageBase + it * 2} 0 R" }}] >>")
        F.entries.forEachIndexed { i, f -> obj(fontBase + i, "<< /Type /Font /Subtype /Type1 /BaseFont /${f.base} /Encoding /WinAnsiEncoding >>") }
        images.forEachIndexed { i, im ->
            offsets += out.size()
            w("${imgBase + i} 0 obj\n<< /Type /XObject /Subtype /Image /Width ${im.width} /Height ${im.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${im.jpeg.size} >>\nstream\n")
            out.write(im.jpeg); w("\nendstream\nendobj\n")
        }
        val fonts = F.entries.mapIndexed { i, f -> "/${f.res} ${fontBase + i} 0 R" }.joinToString(" ")
        val xobj = if (images.isEmpty()) "" else " /XObject << ${images.indices.joinToString(" ") { "/Im$it ${imgBase + it} 0 R" }} >>"
        pages.forEachIndexed { i, content ->
            val c = content.toString() + "BT 0.55 0.55 0.58 rg /F1 8 Tf ${fmt(pageW / 2 - 10)} 30 Td (${i + 1} / $total) Tj ET\n"
            val data = c.toByteArray(Charsets.ISO_8859_1)
            obj(pageBase + i * 2, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageW $pageH] /Resources << /Font << $fonts >>$xobj >> /Contents ${pageBase + i * 2 + 1} 0 R >>")
            offsets += out.size()
            w("${pageBase + i * 2 + 1} 0 obj\n<< /Length ${data.size} >>\nstream\n"); out.write(data); w("\nendstream\nendobj\n")
        }
        val xref = out.size()
        val count = offsets.size + 1
        w("xref\n0 $count\n0000000000 65535 f \n")
        // Objekte wurden in Nummernreihenfolge geschrieben
        for (o in offsets) w(String.format("%010d 00000 n \n", o))
        w("trailer\n<< /Size $count /Root 1 0 R /Info << /Producer (PocketNote) >> >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    companion object {
        private val df = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMAN)
        fun metaLine(notebook: String?, modified: Long) = listOfNotNull(notebook, if (modified > 1) "geändert " + df.format(Date(modified)) else null).joinToString(" · ")
    }
}
