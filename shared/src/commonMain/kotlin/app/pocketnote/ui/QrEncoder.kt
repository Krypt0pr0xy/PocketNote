package app.pocketnote.ui

/**
 * QR-Code-Erzeugung (Byte-Modus, Fehlerkorrektur M), reines Kotlin nach dem Verfahren von
 * Project Nayuki (MIT). Liefert eine quadratische Matrix (true = dunkel), ohne Ruhezone.
 */
object QrEncoder {
    private val ECC_M = intArrayOf(-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28)
    private val BLOCKS_M = intArrayOf(-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49)
    private const val ECL_FORMAT_M = 0

    class Matrix(val size: Int, private val m: Array<BooleanArray>) { operator fun get(x: Int, y: Int) = m[y][x] }

    private fun rawModules(ver: Int): Int {
        var r = (16 * ver + 128) * ver + 64
        if (ver >= 2) { val n = ver / 7 + 2; r -= (25 * n - 10) * n - 55; if (ver >= 7) r -= 36 }
        return r
    }
    private fun dataCodewords(ver: Int) = rawModules(ver) / 8 - ECC_M[ver] * BLOCKS_M[ver]

    fun encode(text: String): Matrix {
        val data = text.encodeToByteArray()
        var ver = 1
        while (true) {
            val ccBits = if (ver <= 9) 8 else 16
            if (4 + ccBits + data.size * 8 <= dataCodewords(ver) * 8) break
            ver++; require(ver <= 40) { "Text zu lang für QR-Code" }
        }
        val bits = ArrayList<Boolean>()
        fun put(v: Int, n: Int) { for (i in n - 1 downTo 0) bits += (v ushr i) and 1 == 1 }
        put(4, 4); put(data.size, if (ver <= 9) 8 else 16)
        for (b in data) put(b.toInt() and 0xff, 8)
        val cap = dataCodewords(ver) * 8
        put(0, minOf(4, cap - bits.size))
        put(0, (8 - bits.size % 8) % 8)
        var pad = 0xEC
        while (bits.size < cap) { put(pad, 8); pad = pad xor 0xEC xor 0x11 }
        val codewords = ByteArray(bits.size / 8) { i -> var v = 0; for (k in 0 until 8) v = (v shl 1) or (if (bits[8 * i + k]) 1 else 0); v.toByte() }
        val all = addEcc(codewords, ver)
        return draw(ver, all)
    }

    // ---------- Reed-Solomon ----------
    private fun mulGf(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) { z = (z shl 1) xor ((z ushr 7) * 0x11D); z = z xor (((y ushr i) and 1) * x) }
        return z and 0xff
    }

    private fun divisor(degree: Int): IntArray {
        val r = IntArray(degree); r[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) { r[j] = mulGf(r[j], root); if (j + 1 < degree) r[j] = r[j] xor r[j + 1] }
            root = mulGf(root, 0x02)
        }
        return r
    }

    private fun remainder(data: ByteArray, div: IntArray): IntArray {
        val r = IntArray(div.size)
        for (b in data) {
            val f = (b.toInt() and 0xff) xor r[0]
            for (i in 0 until r.size - 1) r[i] = r[i + 1]
            r[r.size - 1] = 0
            for (i in r.indices) r[i] = r[i] xor mulGf(div[i], f)
        }
        return r
    }

    private fun addEcc(data: ByteArray, ver: Int): ByteArray {
        val numBlocks = BLOCKS_M[ver]; val eccLen = ECC_M[ver]
        val raw = rawModules(ver) / 8
        val numShort = numBlocks - raw % numBlocks
        val shortLen = raw / numBlocks
        val div = divisor(eccLen)
        val blocks = ArrayList<ByteArray>()
        var k = 0
        for (i in 0 until numBlocks) {
            val dl = shortLen - eccLen + (if (i < numShort) 0 else 1)
            val dat = data.copyOfRange(k, k + dl); k += dl
            val ecc = remainder(dat, div)
            // kurze Blöcke bekommen eine Lücke, damit alle gleich lang sind
            val blk = ByteArray(shortLen + 1)
            dat.copyInto(blk, 0)
            for (j in ecc.indices) blk[shortLen + 1 - eccLen + j] = ecc[j].toByte()
            blocks += blk
        }
        val out = ArrayList<Byte>()
        for (i in 0 until shortLen + 1) for (j in 0 until numBlocks) {
            if (i != shortLen - eccLen || j >= numShort) out += blocks[j][i]
        }
        return out.toByteArray()
    }

    // ---------- Zeichnen ----------
    private fun draw(ver: Int, cw: ByteArray): Matrix {
        val size = ver * 4 + 17
        val mod = Array(size) { BooleanArray(size) }
        val fn = Array(size) { BooleanArray(size) }
        fun set(x: Int, y: Int, d: Boolean) { mod[y][x] = d; fn[y][x] = true }
        // Timing
        for (i in 0 until size) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        // Finder
        fun finder(cx: Int, cy: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val d = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)); val x = cx + dx; val y = cy + dy
                if (x in 0 until size && y in 0 until size) set(x, y, d != 2 && d != 4)
            }
        }
        finder(3, 3); finder(size - 4, 3); finder(3, size - 4)
        // Ausrichtung
        val align = alignmentPositions(ver)
        for (i in align.indices) for (j in align.indices) {
            if ((i == 0 && j == 0) || (i == 0 && j == align.size - 1) || (i == align.size - 1 && j == 0)) continue
            for (dy in -2..2) for (dx in -2..2) set(align[i] + dx, align[j] + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
        }
        fun format(mask: Int) {
            val data = (ECL_FORMAT_M shl 3) or mask
            var rem = data
            for (i in 0 until 10) rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
            val bits = ((data shl 10) or rem) xor 0x5412
            fun b(i: Int) = (bits ushr i) and 1 == 1
            for (i in 0..5) set(8, i, b(i))
            set(8, 7, b(6)); set(8, 8, b(7)); set(7, 8, b(8))
            for (i in 9 until 15) set(14 - i, 8, b(i))
            for (i in 0 until 8) set(size - 1 - i, 8, b(i))
            for (i in 8 until 15) set(8, size - 15 + i, b(i))
            set(8, size - 8, true)
        }
        format(0)
        if (ver >= 7) {
            var rem = ver
            for (i in 0 until 12) rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
            val bits = (ver shl 12) or rem
            for (i in 0 until 18) {
                val bit = (bits ushr i) and 1 == 1
                val a = size - 11 + i % 3; val b = i / 3
                set(a, b, bit); set(b, a, bit)
            }
        }
        // Daten im Zickzack
        var i = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until size) for (j in 0 until 2) {
                val x = right - j
                val upward = ((right + 1) and 2) == 0
                val y = if (upward) size - 1 - vert else vert
                if (!fn[y][x] && i < cw.size * 8) { mod[y][x] = ((cw[i ushr 3].toInt() ushr (7 - (i and 7))) and 1) == 1; i++ }
            }
            right -= 2
        }
        // beste Maske wählen
        var best = 0; var bestPen = Int.MAX_VALUE
        for (m in 0 until 8) {
            applyMask(mod, fn, m); format(m)
            val p = penalty(mod)
            if (p < bestPen) { best = m; bestPen = p }
            applyMask(mod, fn, m)
        }
        applyMask(mod, fn, best); format(best)
        return Matrix(size, mod)
    }

    private fun alignmentPositions(ver: Int): IntArray {
        if (ver == 1) return IntArray(0)
        val num = ver / 7 + 2
        val size = ver * 4 + 17
        val step = if (ver == 32) 26 else (ver * 4 + num * 2 + 1) / (num * 2 - 2) * 2
        val r = IntArray(num); r[0] = 6
        var pos = size - 7
        for (i in num - 1 downTo 1) { r[i] = pos; pos -= step }
        return r
    }

    private fun applyMask(mod: Array<BooleanArray>, fn: Array<BooleanArray>, m: Int) {
        val size = mod.size
        for (y in 0 until size) for (x in 0 until size) {
            val inv = when (m) {
                0 -> (x + y) % 2 == 0; 1 -> y % 2 == 0; 2 -> x % 3 == 0; 3 -> (x + y) % 3 == 0
                4 -> (x / 3 + y / 2) % 2 == 0; 5 -> x * y % 2 + x * y % 3 == 0
                6 -> (x * y % 2 + x * y % 3) % 2 == 0; else -> ((x + y) % 2 + x * y % 3) % 2 == 0
            }
            if (inv && !fn[y][x]) mod[y][x] = !mod[y][x]
        }
    }

    /** Vereinfachte Strafpunkte (Läufe, 2x2-Blöcke, Finder-ähnliche Muster, Gleichgewicht). */
    private fun penalty(mod: Array<BooleanArray>): Int {
        val size = mod.size; var r = 0
        fun line(get: (Int) -> Boolean) {
            var run = 1
            for (i in 1 until size) { if (get(i) == get(i - 1)) { run++; if (run == 5) r += 3 else if (run > 5) r++ } else run = 1 }
            for (i in 0..size - 11) {
                val p = (0 until 11).map { get(i + it) }
                if (p == PAT1 || p == PAT2) r += 40
            }
        }
        for (y in 0 until size) line { mod[y][it] }
        for (x in 0 until size) line { mod[it][x] }
        for (y in 0 until size - 1) for (x in 0 until size - 1) { val c = mod[y][x]; if (c == mod[y][x + 1] && c == mod[y + 1][x] && c == mod[y + 1][x + 1]) r += 3 }
        val dark = mod.sumOf { row -> row.count { it } }
        val total = size * size
        val k = (kotlin.math.abs(dark * 20 - total * 10) + total - 1) / total - 1
        r += k * 10
        return r
    }

    private val PAT1 = listOf(true, false, true, true, true, false, true, false, false, false, false)
    private val PAT2 = PAT1.reversed()
}
