@file:OptIn(ExperimentalUnsignedTypes::class)

package app.pocketnote.crypto.pure

/** Keccak-f[1600]: SHA3-256, SHA3-512, SHAKE128, SHAKE256 (FIPS 202), für ML-KEM. */
class Keccak(private val rate: Int, private val pad: Byte) {
    private val s = LongArray(25)
    private val buf = ByteArray(rate)
    private var pos = 0
    private var squeezing = false

    fun update(b: ByteArray): Keccak {
        check(!squeezing)
        for (x in b) { buf[pos++] = x; if (pos == rate) { absorbBlock(); pos = 0 } }
        return this
    }

    private fun absorbBlock() {
        for (i in 0 until rate / 8) {
            var v = 0L
            for (k in 7 downTo 0) v = (v shl 8) or (buf[8 * i + k].toLong() and 0xff)
            s[i] = s[i] xor v
        }
        permute(s)
    }

    private fun finish() {
        for (i in pos until rate) buf[i] = 0
        buf[pos] = (buf[pos].toInt() xor pad.toInt()).toByte()
        buf[rate - 1] = (buf[rate - 1].toInt() xor 0x80).toByte()
        absorbBlock()
        squeezing = true; pos = 0
        extract()
    }

    private fun extract() { for (i in 0 until rate) buf[i] = (s[i / 8] ushr (8 * (i % 8))).toByte() }

    fun squeeze(n: Int): ByteArray {
        if (!squeezing) finish()
        val out = ByteArray(n)
        for (i in 0 until n) {
            if (pos == rate) { permute(s); extract(); pos = 0 }
            out[i] = buf[pos++]
        }
        return out
    }

    companion object {
        fun sha3_256(vararg p: ByteArray) = Keccak(136, 0x06).apply { p.forEach { update(it) } }.squeeze(32)
        fun sha3_512(vararg p: ByteArray) = Keccak(72, 0x06).apply { p.forEach { update(it) } }.squeeze(64)
        fun shake128() = Keccak(168, 0x1f)
        fun shake256(n: Int, vararg p: ByteArray) = Keccak(136, 0x1f).apply { p.forEach { update(it) } }.squeeze(n)

        private val RC = ulongArrayOf(
            0x0000000000000001uL, 0x0000000000008082uL, 0x800000000000808AuL, 0x8000000080008000uL,
            0x000000000000808BuL, 0x0000000080000001uL, 0x8000000080008081uL, 0x8000000000008009uL,
            0x000000000000008AuL, 0x0000000000000088uL, 0x0000000080008009uL, 0x000000008000000AuL,
            0x000000008000808BuL, 0x800000000000008BuL, 0x8000000000008089uL, 0x8000000000008003uL,
            0x8000000000008002uL, 0x8000000000000080uL, 0x000000000000800AuL, 0x800000008000000AuL,
            0x8000000080008081uL, 0x8000000000008080uL, 0x0000000080000001uL, 0x8000000080008008uL,
        ).map { it.toLong() }.toLongArray()
        private val ROT = intArrayOf(0, 1, 62, 28, 27, 36, 44, 6, 55, 20, 3, 10, 43, 25, 39, 41, 45, 15, 21, 8, 18, 2, 61, 56, 14)

        fun permute(a: LongArray) {
            val c = LongArray(5); val b = LongArray(25)
            for (round in 0 until 24) {
                for (x in 0 until 5) c[x] = a[x] xor a[x + 5] xor a[x + 10] xor a[x + 15] xor a[x + 20]
                for (x in 0 until 5) {
                    val d = c[(x + 4) % 5] xor c[(x + 1) % 5].rotateLeft(1)
                    for (y in 0 until 25 step 5) a[y + x] = a[y + x] xor d
                }
                // rho + pi: B[y, 2x+3y] = rot(A[x, y])
                for (x in 0 until 5) for (y in 0 until 5) {
                    val i = x + 5 * y
                    b[y + 5 * ((2 * x + 3 * y) % 5)] = a[i].rotateLeft(ROT[i])
                }
                for (y in 0 until 25 step 5) for (x in 0 until 5) a[y + x] = b[y + x] xor (b[y + (x + 1) % 5].inv() and b[y + (x + 2) % 5])
                a[0] = a[0] xor RC[round]
            }
        }
    }
}
