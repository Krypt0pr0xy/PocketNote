package app.pocketnote.crypto.pure

/** Nicht-negative Ganzzahl beliebiger Grösse (32-Bit-Limbs, little endian) – genug für SRP-6a. */
class BigNat private constructor(private val m: IntArray) : Comparable<BigNat> {
    private val len: Int get() { var n = m.size; while (n > 0 && m[n - 1] == 0) n--; return n }

    val isZero get() = len == 0

    fun bitLength(): Int { val n = len; if (n == 0) return 0; return 32 * (n - 1) + (32 - m[n - 1].countLeadingZeroBits()) }

    fun testBit(i: Int): Boolean { val w = i / 32; return w < m.size && (m[w] ushr (i % 32)) and 1 == 1 }

    override fun compareTo(other: BigNat): Int {
        val a = len; val b = other.len
        if (a != b) return a.compareTo(b)
        for (i in a - 1 downTo 0) { val x = m[i].toUInt(); val y = other.m[i].toUInt(); if (x != y) return x.compareTo(y) }
        return 0
    }

    override fun equals(other: Any?) = other is BigNat && compareTo(other) == 0
    override fun hashCode() = m.copyOf(len).contentHashCode()

    operator fun plus(o: BigNat): BigNat {
        val n = maxOf(len, o.len) + 1; val r = IntArray(n); var c = 0L
        for (i in 0 until n) { val s = limb(i) + o.limb(i) + c; r[i] = s.toInt(); c = s ushr 32 }
        return BigNat(r)
    }

    /** this - o, verlangt this >= o. */
    operator fun minus(o: BigNat): BigNat {
        require(this >= o)
        val n = len; val r = IntArray(n); var b = 0L
        for (i in 0 until n) { var d = limb(i) - o.limb(i) - b; b = if (d < 0) { d += 1L shl 32; 1 } else 0; r[i] = d.toInt() }
        return BigNat(r)
    }

    operator fun times(o: BigNat): BigNat {
        val a = len; val b = o.len
        if (a == 0 || b == 0) return ZERO
        val r = IntArray(a + b)
        for (i in 0 until a) {
            var c = 0L; val x = limb(i)
            for (j in 0 until b) {
                val t = x * o.limb(j) + (r[i + j].toLong() and MASK) + c
                r[i + j] = t.toInt(); c = t ushr 32
            }
            r[i + b] = c.toInt()
        }
        return BigNat(r)
    }

    private fun limb(i: Int): Long = if (i < m.size) m[i].toLong() and MASK else 0L

    /** this mod n (Knuth, Algorithmus D). */
    operator fun rem(n: BigNat): BigNat = divRem(n).second

    fun divRem(d: BigNat): Pair<BigNat, BigNat> {
        require(!d.isZero) { "Division durch 0" }
        if (this < d) return ZERO to this
        val dl = d.len
        if (dl == 1) {
            val dv = d.limb(0); var r = 0L; val q = IntArray(len)
            for (i in len - 1 downTo 0) { val cur = (r shl 32) or limb(i); q[i] = (cur.toULong() / dv.toULong()).toInt(); r = (cur.toULong() % dv.toULong()).toLong() }
            return BigNat(q) to of(r)
        }
        val s = d.m[dl - 1].countLeadingZeroBits()
        val v = d.shl(s).m.copyOf(dl)
        val ul = len
        val u = this.shl(s).m.copyOf(ul + 1)
        val q = IntArray(ul - dl + 1)
        val vTop = v[dl - 1].toLong() and MASK; val vNext = v[dl - 2].toLong() and MASK
        for (j in ul - dl downTo 0) {
            val num = ((u[j + dl].toLong() and MASK) shl 32) or (u[j + dl - 1].toLong() and MASK)
            var qhat = (num.toULong() / vTop.toULong()).toLong()
            var rhat = (num.toULong() % vTop.toULong()).toLong()
            while (qhat >= (1L shl 32) || (qhat.toULong() * vNext.toULong()) > ((rhat shl 32) or (u[j + dl - 2].toLong() and MASK)).toULong()) {
                qhat--; rhat += vTop
                if (rhat >= (1L shl 32)) break
            }
            // u[j..j+dl] -= qhat * v
            var borrow = 0L; var carry = 0L
            for (i in 0 until dl) {
                val p = qhat * (v[i].toLong() and MASK) + carry
                carry = p ushr 32
                val t = (u[i + j].toLong() and MASK) - (p and MASK) - borrow
                u[i + j] = t.toInt(); borrow = if (t < 0) 1 else 0
            }
            val t = (u[j + dl].toLong() and MASK) - carry - borrow
            u[j + dl] = t.toInt()
            if (t < 0) {
                qhat--
                var c = 0L
                for (i in 0 until dl) { val sum = (u[i + j].toLong() and MASK) + (v[i].toLong() and MASK) + c; u[i + j] = sum.toInt(); c = sum ushr 32 }
                u[j + dl] = (u[j + dl] + c.toInt())
            }
            q[j] = qhat.toInt()
        }
        val r = BigNat(u.copyOf(dl)).shr(s)
        return BigNat(q) to r
    }

    fun shl(bits: Int): BigNat {
        if (bits == 0) return BigNat(m.copyOf(len + 1))
        val w = bits / 32; val b = bits % 32; val n = len
        val r = IntArray(n + w + 1)
        for (i in 0 until n) {
            val x = limb(i)
            r[i + w] = r[i + w] or (x shl b).toInt()
            if (b != 0) r[i + w + 1] = (x ushr (32 - b)).toInt()
        }
        return BigNat(r)
    }

    fun shr(bits: Int): BigNat {
        val w = bits / 32; val b = bits % 32; val n = len
        if (w >= n) return ZERO
        val r = IntArray(n - w)
        for (i in w until n) {
            val lo = limb(i) ushr b
            val hi = if (b != 0) (limb(i + 1) shl (32 - b)) and MASK else 0L
            r[i - w] = (lo or hi).toInt()
        }
        return BigNat(r)
    }

    fun modPow(e: BigNat, n: BigNat): BigNat {
        var r = ONE % n; val base = this % n
        for (i in e.bitLength() - 1 downTo 0) {
            r = (r * r) % n
            if (e.testBit(i)) r = (r * base) % n
        }
        return r
    }

    /** Big-endian, ohne führende Nullen (0 -> leeres Array). */
    fun toBytes(): ByteArray {
        val bl = (bitLength() + 7) / 8
        return ByteArray(bl) { i -> (limb((bl - 1 - i) / 4) ushr (8 * ((bl - 1 - i) % 4))).toByte() }
    }

    /** Wie java.math.BigInteger.toByteArray() für positive Zahlen (Vorzeichenbyte falls nötig). */
    fun toTwosComplement(): ByteArray {
        val b = toBytes()
        return if (b.isEmpty()) byteArrayOf(0) else if (b[0] < 0) byteArrayOf(0) + b else b
    }

    /** Auf [n] Byte links mit Nullen auffüllen (BigIntegers.asUnsignedByteArray). */
    fun toBytes(n: Int): ByteArray { val b = toBytes(); require(b.size <= n); return ByteArray(n - b.size) + b }

    fun toHex(): String = if (isZero) "0" else toBytes().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }.trimStart('0')

    override fun toString() = toHex()

    companion object {
        private const val MASK = 0xffffffffL
        val ZERO = BigNat(IntArray(0))
        val ONE = of(1)

        fun of(v: Long): BigNat { require(v >= 0); return BigNat(intArrayOf(v.toInt(), (v ushr 32).toInt())) }

        fun fromBytes(b: ByteArray): BigNat {
            val n = (b.size + 3) / 4; val r = IntArray(n)
            for (i in b.indices) { val pos = b.size - 1 - i; r[pos / 4] = r[pos / 4] or ((b[i].toInt() and 0xff) shl (8 * (pos % 4))) }
            return BigNat(r)
        }

        fun fromHex(s: String): BigNat {
            val t = s.trim().lowercase()
            require(t.isNotEmpty() && t.all { it in '0'..'9' || it in 'a'..'f' }) { "keine Hex-Zahl" }
            val p = if (t.length % 2 == 1) "0$t" else t
            return fromBytes(ByteArray(p.length / 2) { p.substring(2 * it, 2 * it + 2).toInt(16).toByte() })
        }
    }
}
