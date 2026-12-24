@file:OptIn(ExperimentalUnsignedTypes::class)

package app.pocketnote.crypto.pure

/** SHA-256 und SHA-512 (FIPS 180-4), reines Kotlin für Plattformen ohne JCA (iOS). */
class Sha256 {
    private val h = uintArrayOf(0x6a09e667u, 0xbb67ae85u, 0x3c6ef372u, 0xa54ff53au, 0x510e527fu, 0x9b05688cu, 0x1f83d9abu, 0x5be0cd19u).map { it.toInt() }.toIntArray()
    private val buf = ByteArray(64)
    private var bufLen = 0
    private var total = 0L
    private val w = IntArray(64)

    fun update(b: ByteArray, off: Int = 0, len: Int = b.size - off): Sha256 {
        var i = off; val end = off + len
        total += len
        while (i < end) {
            val n = minOf(64 - bufLen, end - i)
            b.copyInto(buf, bufLen, i, i + n); bufLen += n; i += n
            if (bufLen == 64) { block(buf, 0); bufLen = 0 }
        }
        return this
    }

    fun digest(): ByteArray {
        val bits = total * 8
        update(byteArrayOf(0x80.toByte()))
        while (bufLen != 56) update(byteArrayOf(0))
        val l = ByteArray(8) { (bits ushr (56 - 8 * it)).toByte() }
        update(l)
        return ByteArray(32) { (h[it / 4] ushr (24 - 8 * (it % 4))).toByte() }
    }

    private fun block(b: ByteArray, o: Int) {
        for (t in 0 until 16) w[t] = ((b[o + 4 * t].toInt() and 0xff) shl 24) or ((b[o + 4 * t + 1].toInt() and 0xff) shl 16) or ((b[o + 4 * t + 2].toInt() and 0xff) shl 8) or (b[o + 4 * t + 3].toInt() and 0xff)
        for (t in 16 until 64) {
            val s0 = w[t - 15].rotateRight(7) xor w[t - 15].rotateRight(18) xor (w[t - 15] ushr 3)
            val s1 = w[t - 2].rotateRight(17) xor w[t - 2].rotateRight(19) xor (w[t - 2] ushr 10)
            w[t] = w[t - 16] + s0 + w[t - 7] + s1
        }
        var a = h[0]; var bb = h[1]; var c = h[2]; var d = h[3]; var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
        for (t in 0 until 64) {
            val t1 = hh + (e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)) + ((e and f) xor (e.inv() and g)) + K[t] + w[t]
            val t2 = (a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)) + ((a and bb) xor (a and c) xor (bb and c))
            hh = g; g = f; f = e; e = d + t1; d = c; c = bb; bb = a; a = t1 + t2
        }
        h[0] += a; h[1] += bb; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
    }

    companion object {
        private val K = uintArrayOf(
            0x428a2f98u, 0x71374491u, 0xb5c0fbcfu, 0xe9b5dba5u, 0x3956c25bu, 0x59f111f1u, 0x923f82a4u, 0xab1c5ed5u,
            0xd807aa98u, 0x12835b01u, 0x243185beu, 0x550c7dc3u, 0x72be5d74u, 0x80deb1feu, 0x9bdc06a7u, 0xc19bf174u,
            0xe49b69c1u, 0xefbe4786u, 0x0fc19dc6u, 0x240ca1ccu, 0x2de92c6fu, 0x4a7484aau, 0x5cb0a9dcu, 0x76f988dau,
            0x983e5152u, 0xa831c66du, 0xb00327c8u, 0xbf597fc7u, 0xc6e00bf3u, 0xd5a79147u, 0x06ca6351u, 0x14292967u,
            0x27b70a85u, 0x2e1b2138u, 0x4d2c6dfcu, 0x53380d13u, 0x650a7354u, 0x766a0abbu, 0x81c2c92eu, 0x92722c85u,
            0xa2bfe8a1u, 0xa81a664bu, 0xc24b8b70u, 0xc76c51a3u, 0xd192e819u, 0xd6990624u, 0xf40e3585u, 0x106aa070u,
            0x19a4c116u, 0x1e376c08u, 0x2748774cu, 0x34b0bcb5u, 0x391c0cb3u, 0x4ed8aa4au, 0x5b9cca4fu, 0x682e6ff3u,
            0x748f82eeu, 0x78a5636fu, 0x84c87814u, 0x8cc70208u, 0x90befffau, 0xa4506cebu, 0xbef9a3f7u, 0xc67178f2u,
        ).map { it.toInt() }.toIntArray()

        fun hash(vararg parts: ByteArray): ByteArray = Sha256().apply { parts.forEach { update(it) } }.digest()
    }
}

class Sha512 {
    private val h = ulongArrayOf(
        0x6a09e667f3bcc908uL, 0xbb67ae8584caa73buL, 0x3c6ef372fe94f82buL, 0xa54ff53a5f1d36f1uL,
        0x510e527fade682d1uL, 0x9b05688c2b3e6c1fuL, 0x1f83d9abfb41bd6buL, 0x5be0cd19137e2179uL,
    ).map { it.toLong() }.toLongArray()
    private val buf = ByteArray(128)
    private var bufLen = 0
    private var total = 0L
    private val w = LongArray(80)

    fun update(b: ByteArray, off: Int = 0, len: Int = b.size - off): Sha512 {
        var i = off; val end = off + len
        total += len
        while (i < end) {
            val n = minOf(128 - bufLen, end - i)
            b.copyInto(buf, bufLen, i, i + n); bufLen += n; i += n
            if (bufLen == 128) { block(buf); bufLen = 0 }
        }
        return this
    }

    fun digest(): ByteArray {
        val bits = total * 8
        update(byteArrayOf(0x80.toByte()))
        while (bufLen != 112) update(byteArrayOf(0))
        update(ByteArray(8))
        update(ByteArray(8) { (bits ushr (56 - 8 * it)).toByte() })
        return ByteArray(64) { (h[it / 8] ushr (56 - 8 * (it % 8))).toByte() }
    }

    private fun block(b: ByteArray) {
        for (t in 0 until 16) { var v = 0L; for (k in 0 until 8) v = (v shl 8) or (b[8 * t + k].toLong() and 0xff); w[t] = v }
        for (t in 16 until 80) {
            val s0 = w[t - 15].rotateRight(1) xor w[t - 15].rotateRight(8) xor (w[t - 15] ushr 7)
            val s1 = w[t - 2].rotateRight(19) xor w[t - 2].rotateRight(61) xor (w[t - 2] ushr 6)
            w[t] = w[t - 16] + s0 + w[t - 7] + s1
        }
        var a = h[0]; var bb = h[1]; var c = h[2]; var d = h[3]; var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
        for (t in 0 until 80) {
            val t1 = hh + (e.rotateRight(14) xor e.rotateRight(18) xor e.rotateRight(41)) + ((e and f) xor (e.inv() and g)) + K[t] + w[t]
            val t2 = (a.rotateRight(28) xor a.rotateRight(34) xor a.rotateRight(39)) + ((a and bb) xor (a and c) xor (bb and c))
            hh = g; g = f; f = e; e = d + t1; d = c; c = bb; bb = a; a = t1 + t2
        }
        h[0] += a; h[1] += bb; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
    }

    companion object {
        private val K = ulongArrayOf(
            0x428a2f98d728ae22uL, 0x7137449123ef65cduL, 0xb5c0fbcfec4d3b2fuL, 0xe9b5dba58189dbbcuL, 0x3956c25bf348b538uL,
            0x59f111f1b605d019uL, 0x923f82a4af194f9buL, 0xab1c5ed5da6d8118uL, 0xd807aa98a3030242uL, 0x12835b0145706fbeuL,
            0x243185be4ee4b28cuL, 0x550c7dc3d5ffb4e2uL, 0x72be5d74f27b896fuL, 0x80deb1fe3b1696b1uL, 0x9bdc06a725c71235uL,
            0xc19bf174cf692694uL, 0xe49b69c19ef14ad2uL, 0xefbe4786384f25e3uL, 0x0fc19dc68b8cd5b5uL, 0x240ca1cc77ac9c65uL,
            0x2de92c6f592b0275uL, 0x4a7484aa6ea6e483uL, 0x5cb0a9dcbd41fbd4uL, 0x76f988da831153b5uL, 0x983e5152ee66dfabuL,
            0xa831c66d2db43210uL, 0xb00327c898fb213fuL, 0xbf597fc7beef0ee4uL, 0xc6e00bf33da88fc2uL, 0xd5a79147930aa725uL,
            0x06ca6351e003826fuL, 0x142929670a0e6e70uL, 0x27b70a8546d22ffcuL, 0x2e1b21385c26c926uL, 0x4d2c6dfc5ac42aeduL,
            0x53380d139d95b3dfuL, 0x650a73548baf63deuL, 0x766a0abb3c77b2a8uL, 0x81c2c92e47edaee6uL, 0x92722c851482353buL,
            0xa2bfe8a14cf10364uL, 0xa81a664bbc423001uL, 0xc24b8b70d0f89791uL, 0xc76c51a30654be30uL, 0xd192e819d6ef5218uL,
            0xd69906245565a910uL, 0xf40e35855771202auL, 0x106aa07032bbd1b8uL, 0x19a4c116b8d2d0c8uL, 0x1e376c085141ab53uL,
            0x2748774cdf8eeb99uL, 0x34b0bcb5e19b48a8uL, 0x391c0cb3c5c95a63uL, 0x4ed8aa4ae3418acbuL, 0x5b9cca4f7763e373uL,
            0x682e6ff3d6b2b8a3uL, 0x748f82ee5defb2fcuL, 0x78a5636f43172f60uL, 0x84c87814a1f0ab72uL, 0x8cc702081a6439ecuL,
            0x90befffa23631e28uL, 0xa4506cebde82bde9uL, 0xbef9a3f7b2c67915uL, 0xc67178f2e372532buL, 0xca273eceea26619cuL,
            0xd186b8c721c0c207uL, 0xeada7dd6cde0eb1euL, 0xf57d4f7fee6ed178uL, 0x06f067aa72176fbauL, 0x0a637dc5a2c898a6uL,
            0x113f9804bef90daeuL, 0x1b710b35131c471buL, 0x28db77f523047d84uL, 0x32caab7b40c72493uL, 0x3c9ebe0a15c9bebcuL,
            0x431d67c49c100d4cuL, 0x4cc5d4becb3e42b6uL, 0x597f299cfc657e2auL, 0x5fcb6fab3ad6faecuL, 0x6c44198c4a475817uL,
        ).map { it.toLong() }.toLongArray()

        fun hash(vararg parts: ByteArray): ByteArray = Sha512().apply { parts.forEach { update(it) } }.digest()
    }
}

object Hmac {
    fun sha256(key: ByteArray, vararg parts: ByteArray): ByteArray {
        val k = (if (key.size > 64) Sha256.hash(key) else key).copyOf(64)
        val ipad = ByteArray(64) { (k[it].toInt() xor 0x36).toByte() }
        val opad = ByteArray(64) { (k[it].toInt() xor 0x5c).toByte() }
        val inner = Sha256().update(ipad).also { s -> parts.forEach { s.update(it) } }.digest()
        return Sha256().update(opad).update(inner).digest()
    }
}
