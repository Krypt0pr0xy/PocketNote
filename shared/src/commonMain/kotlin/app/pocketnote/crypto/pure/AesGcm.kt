package app.pocketnote.crypto.pure

/** Fehler bei Entschlüsselung/Prüfung (falscher Schlüssel, manipulierte Daten). */
class CryptoException(msg: String) : Exception(msg)

/**
 * AES-256 (FIPS 197) und GCM (SP 800-38D) für 12-Byte-Nonces und 16-Byte-Tag.
 * [blockCipher] erlaubt eine Hardware-Implementierung (iOS: CommonCrypto); sonst reines Kotlin.
 */
class Aes256(key: ByteArray) {
    private val rk: IntArray

    init {
        require(key.size == 32) { "AES-256 braucht 32 Byte" }
        val nk = 8; val nr = 14
        rk = IntArray(4 * (nr + 1))
        for (i in 0 until nk) rk[i] = ((key[4 * i].toInt() and 0xff) shl 24) or ((key[4 * i + 1].toInt() and 0xff) shl 16) or ((key[4 * i + 2].toInt() and 0xff) shl 8) or (key[4 * i + 3].toInt() and 0xff)
        var rcon = 1
        for (i in nk until rk.size) {
            var t = rk[i - 1]
            if (i % nk == 0) {
                t = subWord(t.rotateLeft(8)) xor (rcon shl 24)
                rcon = xt(rcon)
            } else if (i % nk == 4) t = subWord(t)
            rk[i] = rk[i - nk] xor t
        }
    }

    private fun subWord(w: Int) = (SBOX[(w ushr 24) and 0xff] shl 24) or (SBOX[(w ushr 16) and 0xff] shl 16) or (SBOX[(w ushr 8) and 0xff] shl 8) or SBOX[w and 0xff]

    /** Einen 16-Byte-Block verschlüsseln (in-place in [out]). */
    fun encryptBlock(inp: ByteArray, out: ByteArray) {
        val s = IntArray(16) { inp[it].toInt() and 0xff }
        addRound(s, 0)
        for (r in 1 until 14) { subShift(s); mix(s); addRound(s, r) }
        subShift(s); addRound(s, 14)
        for (i in 0 until 16) out[i] = s[i].toByte()
    }

    private fun addRound(s: IntArray, r: Int) {
        for (c in 0 until 4) {
            val w = rk[4 * r + c]
            s[4 * c] = s[4 * c] xor ((w ushr 24) and 0xff); s[4 * c + 1] = s[4 * c + 1] xor ((w ushr 16) and 0xff)
            s[4 * c + 2] = s[4 * c + 2] xor ((w ushr 8) and 0xff); s[4 * c + 3] = s[4 * c + 3] xor (w and 0xff)
        }
    }

    private fun subShift(s: IntArray) {
        val t = IntArray(16)
        // Zustand spaltenweise: s[4*c + r]; ShiftRows: Zeile r um r nach links
        for (c in 0 until 4) for (r in 0 until 4) t[4 * c + r] = SBOX[s[4 * ((c + r) % 4) + r]]
        t.copyInto(s)
    }

    private fun mix(s: IntArray) {
        for (c in 0 until 4) {
            val a0 = s[4 * c]; val a1 = s[4 * c + 1]; val a2 = s[4 * c + 2]; val a3 = s[4 * c + 3]
            val x = a0 xor a1 xor a2 xor a3
            s[4 * c] = a0 xor x xor xt(a0 xor a1)
            s[4 * c + 1] = a1 xor x xor xt(a1 xor a2)
            s[4 * c + 2] = a2 xor x xor xt(a2 xor a3)
            s[4 * c + 3] = a3 xor x xor xt(a3 xor a0)
        }
    }

    companion object {
        private fun xt(a: Int) = ((a shl 1) xor (((a ushr 7) and 1) * 0x1b)) and 0xff

        val SBOX: IntArray = IntArray(256).also { sb ->
            // S-Box aus Inversion in GF(2^8) + affiner Abbildung berechnen
            var p = 1; var q = 1
            do {
                p = p xor ((p shl 1) and 0xff) xor (if (p and 0x80 != 0) 0x1b else 0)
                q = q xor (q shl 1); q = q xor (q shl 2); q = q xor (q shl 4); q = q and 0xff
                if (q and 0x80 != 0) q = q xor 0x09
                val x = q xor (q.rotl8(1)) xor (q.rotl8(2)) xor (q.rotl8(3)) xor (q.rotl8(4))
                sb[p] = (x xor 0x63) and 0xff
            } while (p != 1)
            sb[0] = 0x63
        }

        private fun Int.rotl8(n: Int) = ((this shl n) or (this ushr (8 - n))) and 0xff
    }
}

object AesGcm {
    /** Blockverschlüsselung, austauschbar (iOS: CommonCrypto nach Selbsttest). */
    var blockCipher: (key: ByteArray) -> ((ByteArray, ByteArray) -> Unit) = { k -> val a = Aes256(k); { i, o -> a.encryptBlock(i, o) } }

    private fun gmul(x: LongArray, y: LongArray): LongArray {
        // GF(2^128) mit dem GCM-Polynom, konstante Laufzeit (Masken statt Verzweigungen)
        var z0 = 0L; var z1 = 0L
        var v0 = y[0]; var v1 = y[1]
        for (i in 0 until 128) {
            val bit = if (i < 64) (x[0] ushr (63 - i)) and 1 else (x[1] ushr (127 - i)) and 1
            val m = -bit
            z0 = z0 xor (v0 and m); z1 = z1 xor (v1 and m)
            val lsb = v1 and 1
            v1 = (v1 ushr 1) or (v0 shl 63)
            v0 = (v0 ushr 1) xor ((-lsb) and (0xe1L shl 56))
        }
        return longArrayOf(z0, z1)
    }

    private fun toL(b: ByteArray, o: Int = 0): LongArray {
        var a = 0L; var c = 0L
        for (i in 0 until 8) a = (a shl 8) or (b[o + i].toLong() and 0xff)
        for (i in 8 until 16) c = (c shl 8) or (b[o + i].toLong() and 0xff)
        return longArrayOf(a, c)
    }

    private fun ghash(h: LongArray, aad: ByteArray, c: ByteArray): LongArray {
        var y = longArrayOf(0, 0)
        fun absorb(d: ByteArray) {
            var i = 0
            while (i < d.size) {
                val blk = ByteArray(16); d.copyInto(blk, 0, i, minOf(i + 16, d.size))
                val x = toL(blk); y = gmul(longArrayOf(y[0] xor x[0], y[1] xor x[1]), h); i += 16
            }
        }
        absorb(aad); absorb(c)
        y = gmul(longArrayOf(y[0] xor (aad.size.toLong() * 8), y[1] xor (c.size.toLong() * 8)), h)
        return y
    }

    private fun ctr(enc: (ByteArray, ByteArray) -> Unit, j0: ByteArray, data: ByteArray): ByteArray {
        val out = ByteArray(data.size)
        val cb = j0.copyOf(); val ks = ByteArray(16)
        var ctrv = ((cb[12].toInt() and 0xff) shl 24) or ((cb[13].toInt() and 0xff) shl 16) or ((cb[14].toInt() and 0xff) shl 8) or (cb[15].toInt() and 0xff)
        var i = 0
        while (i < data.size) {
            ctrv++
            cb[12] = (ctrv ushr 24).toByte(); cb[13] = (ctrv ushr 16).toByte(); cb[14] = (ctrv ushr 8).toByte(); cb[15] = ctrv.toByte()
            enc(cb, ks)
            for (k in 0 until minOf(16, data.size - i)) out[i + k] = (data[i + k].toInt() xor ks[k].toInt()).toByte()
            i += 16
        }
        return out
    }

    private fun tag(enc: (ByteArray, ByteArray) -> Unit, j0: ByteArray, aad: ByteArray, c: ByteArray): ByteArray {
        val hb = ByteArray(16); enc(ByteArray(16), hb)
        val s = ghash(toL(hb), aad, c)
        val ej = ByteArray(16); enc(j0, ej)
        return ByteArray(16) { i -> ((if (i < 8) (s[0] ushr (56 - 8 * i)) else (s[1] ushr (120 - 8 * i))).toInt() xor ej[i].toInt()).toByte() }
    }

    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        require(nonce.size == 12)
        val enc = blockCipher(key)
        val j0 = nonce + byteArrayOf(0, 0, 0, 1)
        val c = ctr(enc, j0, plain)
        return c + tag(enc, j0, aad, c)
    }

    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        require(nonce.size == 12)
        if (sealed.size < 16) throw CryptoException("zu kurz")
        val enc = blockCipher(key)
        val j0 = nonce + byteArrayOf(0, 0, 0, 1)
        val c = sealed.copyOf(sealed.size - 16)
        val t = tag(enc, j0, aad, c)
        if (!ctEquals(t, sealed.copyOfRange(sealed.size - 16, sealed.size))) throw CryptoException("Authentisierung fehlgeschlagen")
        return ctr(enc, j0, c)
    }

    fun ctEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var d = 0
        for (i in a.indices) d = d or (a[i].toInt() xor b[i].toInt())
        return d == 0
    }
}
