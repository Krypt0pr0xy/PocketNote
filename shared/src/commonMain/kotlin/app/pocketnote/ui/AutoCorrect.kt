package app.pocketnote.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * Autokorrektur beim Schreiben (läuft auf allen Plattformen gleich, auch ohne Handy-Tastatur):
 * - häufige Tippfehler (deutsch, einige englische) beim Wortende korrigieren
 * - ZWei GRosse Anfangsbuchstaben → einer
 * - Satzanfang gross (auch nach Listenpunkt/Überschrift)
 * - "->" → "→", "<-" → "←", "..." → "…", " - " → " – "
 * Nicht in Code, Links ([[…]]), Adressen, Tags. Rücktaste direkt danach macht die Korrektur rückgängig.
 */
object AutoCorrect {
    data class Fix(val value: TextFieldValue, val undo: TextFieldValue, val word: String)

    private const val BOUNDARY = " \n.,!?;:)"

    private val typos: Map<String, String> = listOf(
        "nciht" to "nicht", "nihct" to "nicht", "ncith" to "nicht", "nicth" to "nicht",
        "ncihts" to "nichts", "nicths" to "nichts", "ihc" to "ich", "udn" to "und", "dsa" to "das",
        "dsas" to "dass", "dasss" to "dass", "auhc" to "auch", "acuh" to "auch", "uach" to "auch",
        "wnen" to "wenn", "abre" to "aber", "odre" to "oder", "oedr" to "oder", "mti" to "mit", "imt" to "mit",
        "snid" to "sind", "habne" to "haben", "ahben" to "haben", "hbae" to "habe", "wreden" to "werden",
        "werdne" to "werden", "knan" to "kann", "nohc" to "noch", "ncoh" to "noch", "shcon" to "schon",
        "scohn" to "schon", "jetz" to "jetzt", "jezt" to "jetzt", "jtzt" to "jetzt", "vileicht" to "vielleicht",
        "vieleicht" to "vielleicht", "vielelicht" to "vielleicht", "wiedr" to "wieder", "imemr" to "immer",
        "dnan" to "dann", "dnen" to "denn", "eien" to "eine", "enie" to "eine", "gbit" to "gibt",
        "wiel" to "weil", "wleche" to "welche", "zmu" to "zum", "ewtas" to "etwas", "etwsa" to "etwas",
        "hetue" to "heute", "huete" to "heute", "mrogen" to "morgen", "mogren" to "morgen", "bitet" to "bitte",
        "btite" to "bitte", "dnake" to "danke", "sher" to "sehr", "veil" to "viel", "veile" to "viele",
        "veilen" to "vielen", "wihctig" to "wichtig", "wichitg" to "wichtig", "fur" to "für", "uber" to "über",
        "eigentlihc" to "eigentlich", "eigendlich" to "eigentlich", "natürlihc" to "natürlich",
        "nähmlich" to "nämlich", "garnicht" to "gar nicht", "garkein" to "gar kein", "garkeine" to "gar keine",
        "standart" to "Standard", "vorraussetzung" to "Voraussetzung", "addresse" to "Adresse",
        "reperatur" to "Reparatur", "maschiene" to "Maschine", "wiederspruch" to "Widerspruch",
        "ergebniss" to "Ergebnis", "zeugniss" to "Zeugnis", "hinderniss" to "Hindernis", "rythmus" to "Rhythmus",
        "entgültig" to "endgültig", "paralell" to "parallel", "agression" to "Aggression",
        "interresse" to "Interesse", "interresant" to "interessant", "intressant" to "interessant",
        "tip" to "Tipp", "porjekt" to "Projekt", "projetk" to "Projekt", "temrin" to "Termin", "termni" to "Termin",
        "notzi" to "Notiz", "zeimlich" to "ziemlich", "ziehmlich" to "ziemlich", "wärend" to "während",
        "nähmlich" to "nämlich", "villeicht" to "vielleicht", "unf" to "und", "teh" to "the",
        "recieve" to "receive", "seperate" to "separate", "definately" to "definitely", "occured" to "occurred",
    ).toMap()

    private val abbrev = setOf("z", "b", "bzw", "usw", "ca", "etc", "nr", "evtl", "inkl", "ggf", "vgl", "bspw", "u", "a", "s", "d", "h", "dr", "prof", "st", "str", "tel", "mio", "mrd", "zb", "eg", "ie", "vs", "min", "max", "ev", "allg")
    private val prefixOnly = Regex("^\\s*(#{1,6} |[-*+] \\[[ xX]] |[-*+] |\\d+[.)] |> )*$")
    private val noBefore = "/_#@.:\\-`=&%$+~|<>"

    /** In einem ```Codeblock``` oder `Code` an Position [pos]? */
    fun inCode(t: String, pos: Int): Boolean {
        val before = t.substring(0, pos)
        if (Regex("(?m)^\\s*```").findAll(before).count() % 2 == 1) return true
        val line = before.substring(before.lastIndexOf('\n') + 1)
        return line.count { it == '`' } % 2 == 1
    }

    private fun replaceRange(n: TextFieldValue, a: Int, b: Int, s: String): TextFieldValue {
        val t = n.text.substring(0, a) + s + n.text.substring(b)
        val d = s.length - (b - a)
        return TextFieldValue(t, TextRange(n.selection.start + d))
    }

    /** Nach Eingabe genau eines Zeichens: Korrektur oder null. */
    fun check(old: TextFieldValue, n: TextFieldValue, ignored: Set<String> = emptySet()): Fix? {
        if (n.text.length != old.text.length + 1 || !n.selection.collapsed) return null
        val c = n.selection.start
        if (c < 2) return null
        val t = n.text
        val ch = t[c - 1]
        if (old.text.substring(0, c - 1) != t.substring(0, c - 1)) return null
        if (inCode(t, c - 1)) return null
        val lineStart = t.lastIndexOf('\n', c - 2) + 1
        val line = t.substring(lineStart, c - 1)

        // Zeichen-Ersetzungen
        if (ch == '.' && t.substring(maxOf(0, c - 3), c) == "..." && (c < 4 || t[c - 4] != '.')) return Fix(replaceRange(n, c - 3, c, "…"), old, "...")
        if (ch == ' ' && c >= 3) {
            val two = t.substring(c - 3, c - 1)
            val sepBefore = c == 3 || t[c - 4].isWhitespace()
            if (two == "->" && sepBefore) return Fix(replaceRange(n, c - 3, c - 1, "→"), old, "->")
            if (two == "<-" && sepBefore) return Fix(replaceRange(n, c - 3, c - 1, "←"), old, "<-")
            if (t[c - 2] == '-' && t[c - 3] == ' ' && line.substring(0, line.length - 2).isNotBlank() && !prefixOnly.matches(line.substring(0, line.length - 1)))
                return Fix(replaceRange(n, c - 2, c - 1, "–"), old, " - ")
        }
        if (ch !in BOUNDARY) return null

        // Wort vor dem Zeichen
        var ws = c - 1
        while (ws > lineStart && (t[ws - 1].isLetter() || t[ws - 1] == '\'')) ws--
        val word = t.substring(ws, c - 1)
        if (word.isEmpty() || word.length > 40 || word in ignored) return null
        if (ws > 0 && (t[ws - 1].isLetterOrDigit() || t[ws - 1] in noBefore)) return null
        val token = line.substringAfterLast(' ')
        if ("://" in token || token.startsWith("www.")) return null
        if (line.lastIndexOf("[[") > line.lastIndexOf("]]")) return null
        if (Regex("\\]\\([^)]*$").containsMatchIn(line)) return null   // [Text](Adresse …

        var w = word
        typos[word.lowercase()]?.let { r -> w = if (word[0].isUpperCase()) r.replaceFirstChar { it.uppercaseChar() } else r }
        if (w == word && w.length >= 3 && w[0].isUpperCase() && w[1].isUpperCase() && w.drop(2).all { it.isLowerCase() }) w = w[0] + w.drop(1).lowercase()
        if (w[0].isLowerCase() && w.drop(1).none { it.isUpperCase() } && sentenceStart(t, lineStart, ws)) w = w.replaceFirstChar { it.uppercaseChar() }
        if (w == word) return null
        return Fix(replaceRange(n, ws, c - 1, w), old, word)
    }

    private fun sentenceStart(t: String, lineStart: Int, ws: Int): Boolean {
        val pre = t.substring(lineStart, ws)
        if (prefixOnly.matches(pre)) return true
        if (!pre.endsWith(" ")) return false
        val p = pre.trimEnd()
        if (p.isEmpty() || p.last() !in ".!?") return false
        if (p.endsWith("...")) return false
        val prevWord = p.dropLast(1).takeLastWhile { !it.isWhitespace() }
        if (prevWord.isEmpty() || prevWord.contains('.') || prevWord.all { it.isDigit() }) return false
        return prevWord.trimStart('(', '"', '„').lowercase() !in abbrev
    }
}
