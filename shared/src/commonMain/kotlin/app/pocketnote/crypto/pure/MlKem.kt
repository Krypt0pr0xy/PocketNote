package app.pocketnote.crypto.pure

/**
 * ML-KEM-768 (FIPS 203), reines Kotlin. Gleiches Format wie BouncyCastle/CryptoKit:
 * öffentlicher Schlüssel 1184 Byte, Chiffrat 1088 Byte, gemeinsames Geheimnis 32 Byte.
 * Reduktionen per Barrett (keine Divisionen mit geheimen Werten).
 */
object MlKem768 {
    private const val N = 256
    private const val Q = 3329
    private const val K = 3
    private const val ETA1 = 2
    private const val ETA2 = 2
    private const val DU = 10
    private const val DV = 4
    const val PK_SIZE = 384 * K + 32
    const val SK_SIZE = 768 * K + 96
    const val CT_SIZE = 32 * (DU * K + DV)

    class KeyPair(val publicKey: ByteArray, val secretKey: ByteArray)

    // ---------- Arithmetik mod q ----------
    private const val BARRETT = 1290167L      // floor(2^32 / q)

    /** a mod q für 0 <= a < 2^31. */
    private fun red(a: Int): Int {
        var r = a - ((a.toLong() * BARRETT) ushr 32).toInt() * Q
        r -= Q; r += (r shr 31) and Q      // bedingt subtrahieren, ohne Verzweigung
        r -= Q; r += (r shr 31) and Q
        return r
    }
    private fun mul(a: Int, b: Int) = red(a * b)
    private fun add(a: Int, b: Int): Int { var r = a + b - Q; r += (r shr 31) and Q; return r }
    private fun sub(a: Int, b: Int): Int { var r = a - b; r += (r shr 31) and Q; return r }

    private fun bitrev7(i: Int): Int { var r = 0; for (b in 0 until 7) r = r or (((i ushr b) and 1) shl (6 - b)); return r }
    private fun powq(base: Int, e: Int): Int { var r = 1; var b = base; var x = e; while (x > 0) { if (x and 1 == 1) r = mul(r, b); b = mul(b, b); x = x ushr 1 }; return r }
    private val ZETAS = IntArray(128) { powq(17, bitrev7(it)) }
    private val GAMMAS = IntArray(128) { powq(17, 2 * bitrev7(it) + 1) }

    private fun ntt(f: IntArray) {
        var i = 1; var len = 128
        while (len >= 2) {
            var start = 0
            while (start < N) {
                val z = ZETAS[i++]
                for (j in start until start + len) { val t = mul(z, f[j + len]); f[j + len] = sub(f[j], t); f[j] = add(f[j], t) }
                start += 2 * len
            }
            len /= 2
        }
    }

    private fun invNtt(f: IntArray) {
        var i = 127; var len = 2
        while (len <= 128) {
            var start = 0
            while (start < N) {
                val z = ZETAS[i--]
                for (j in start until start + len) { val t = f[j]; f[j] = add(t, f[j + len]); f[j + len] = mul(z, sub(f[j + len], t)) }
                start += 2 * len
            }
            len *= 2
        }
        for (j in 0 until N) f[j] = mul(f[j], 3303)
    }

    private fun mulNtt(f: IntArray, g: IntArray): IntArray {
        val h = IntArray(N)
        for (i in 0 until 128) {
            val a0 = f[2 * i]; val a1 = f[2 * i + 1]; val b0 = g[2 * i]; val b1 = g[2 * i + 1]
            h[2 * i] = add(mul(a0, b0), mul(mul(a1, b1), GAMMAS[i]))
            h[2 * i + 1] = add(mul(a0, b1), mul(a1, b0))
        }
        return h
    }

    private fun addTo(a: IntArray, b: IntArray) { for (i in 0 until N) a[i] = add(a[i], b[i]) }

    // ---------- Kodierung ----------
    private fun encode(f: IntArray, d: Int, out: ByteArray, off: Int) {
        var acc = 0L; var bits = 0; var o = off
        for (x in f) {
            acc = acc or (x.toLong() shl bits); bits += d
            while (bits >= 8) { out[o++] = acc.toByte(); acc = acc ushr 8; bits -= 8 }
        }
    }

    private fun decode(b: ByteArray, off: Int, d: Int): IntArray {
        val f = IntArray(N); var acc = 0L; var bits = 0; var o = off
        val mask = (1L shl d) - 1
        for (i in 0 until N) {
            while (bits < d) { acc = acc or ((b[o++].toLong() and 0xff) shl bits); bits += 8 }
            f[i] = (acc and mask).toInt(); acc = acc ushr d; bits -= d
        }
        return f
    }

    private const val DIV44 = 5284525697L   // ceil(2^44 / q): exakte Division durch q ohne Divisionsbefehl

    private fun compress(f: IntArray, d: Int) = IntArray(N) { i ->
        val n = (f[i].toLong() shl d) + Q / 2
        ((n * DIV44) ushr 44).toInt() and ((1 shl d) - 1)
    }

    private fun decompress(f: IntArray, d: Int) = IntArray(N) { i -> ((f[i] * Q + (1 shl (d - 1))) ushr d) }

    // ---------- Stichproben ----------
    private fun sampleNtt(rho: ByteArray, j: Int, i: Int): IntArray {
        val x = Keccak.shake128().update(rho).update(byteArrayOf(j.toByte(), i.toByte()))
        val a = IntArray(N); var n = 0
        while (n < N) {
            val c = x.squeeze(168)
            var p = 0
            while (p + 3 <= 168 && n < N) {
                val c0 = c[p].toInt() and 0xff; val c1 = c[p + 1].toInt() and 0xff; val c2 = c[p + 2].toInt() and 0xff
                val d1 = c0 + 256 * (c1 and 15); val d2 = (c1 shr 4) + 16 * c2
                if (d1 < Q) a[n++] = d1
                if (d2 < Q && n < N) a[n++] = d2
                p += 3
            }
        }
        return a
    }

    private fun cbd(b: ByteArray, eta: Int): IntArray {
        fun bit(k: Int) = ((b[k shr 3].toInt() ushr (k and 7)) and 1)
        return IntArray(N) { i ->
            var x = 0; var y = 0
            for (j in 0 until eta) { x += bit(2 * i * eta + j); y += bit(2 * i * eta + eta + j) }
            sub(x, y)
        }
    }

    private fun prf(s: ByteArray, n: Int, eta: Int) = Keccak.shake256(64 * eta, s, byteArrayOf(n.toByte()))

    private fun matrix(rho: ByteArray) = Array(K) { i -> Array(K) { j -> sampleNtt(rho, j, i) } }

    // ---------- K-PKE ----------
    private fun pkeKeyGen(d: ByteArray): Pair<ByteArray, ByteArray> {
        val g = Keccak.sha3_512(d, byteArrayOf(K.toByte()))
        val rho = g.copyOf(32); val sigma = g.copyOfRange(32, 64)
        val a = matrix(rho)
        var nn = 0
        val s = Array(K) { cbd(prf(sigma, nn++, ETA1), ETA1).also { ntt(it) } }
        val e = Array(K) { cbd(prf(sigma, nn++, ETA1), ETA1).also { ntt(it) } }
        val ek = ByteArray(PK_SIZE); val dk = ByteArray(384 * K)
        for (i in 0 until K) {
            val t = IntArray(N)
            for (j in 0 until K) addTo(t, mulNtt(a[i][j], s[j]))
            addTo(t, e[i])
            encode(t, 12, ek, 384 * i)
            encode(s[i], 12, dk, 384 * i)
        }
        rho.copyInto(ek, 384 * K)
        return ek to dk
    }

    private fun pkeEncrypt(ek: ByteArray, m: ByteArray, r: ByteArray): ByteArray {
        val t = Array(K) { decode(ek, 384 * it, 12) }
        val rho = ek.copyOfRange(384 * K, PK_SIZE)
        val a = matrix(rho)
        var nn = 0
        val y = Array(K) { cbd(prf(r, nn++, ETA1), ETA1).also { ntt(it) } }
        val e1 = Array(K) { cbd(prf(r, nn++, ETA2), ETA2) }
        val e2 = cbd(prf(r, nn, ETA2), ETA2)
        val c = ByteArray(CT_SIZE)
        for (i in 0 until K) {
            val u = IntArray(N)
            for (j in 0 until K) addTo(u, mulNtt(a[j][i], y[j]))
            invNtt(u); addTo(u, e1[i])
            encode(compress(u, DU), DU, c, 32 * DU * i)
        }
        val v = IntArray(N)
        for (j in 0 until K) addTo(v, mulNtt(t[j], y[j]))
        invNtt(v); addTo(v, e2); addTo(v, decompress(decode(m, 0, 1), 1))
        encode(compress(v, DV), DV, c, 32 * DU * K)
        return c
    }

    private fun pkeDecrypt(dk: ByteArray, c: ByteArray): ByteArray {
        val w = decompress(decode(c, 32 * DU * K, DV), DV)
        val acc = IntArray(N)
        for (i in 0 until K) {
            val u = decompress(decode(c, 32 * DU * i, DU), DU); ntt(u)
            addTo(acc, mulNtt(decode(dk, 384 * i, 12), u))
        }
        invNtt(acc)
        for (i in 0 until N) w[i] = sub(w[i], acc[i])
        return ByteArray(32).also { encode(compress(w, 1), 1, it, 0) }
    }

    // ---------- ML-KEM ----------
    fun keyGen(random: (Int) -> ByteArray): KeyPair {
        val d = random(32); val z = random(32)
        val (ek, dkPke) = pkeKeyGen(d)
        return KeyPair(ek, dkPke + ek + Keccak.sha3_256(ek) + z)
    }

    /** Prüft den öffentlichen Schlüssel (FIPS 203: alle Koeffizienten < q). */
    fun validPublicKey(ek: ByteArray): Boolean {
        if (ek.size != PK_SIZE) return false
        for (i in 0 until K) for (x in decode(ek, 384 * i, 12)) if (x >= Q) return false
        return true
    }

    /** (Chiffrat, gemeinsames Geheimnis). */
    fun encaps(ek: ByteArray, random: (Int) -> ByteArray): Pair<ByteArray, ByteArray> {
        require(validPublicKey(ek)) { "ungültiger ML-KEM-Schlüssel" }
        val m = random(32)
        val g = Keccak.sha3_512(m, Keccak.sha3_256(ek))
        val c = pkeEncrypt(ek, m, g.copyOfRange(32, 64))
        return c to g.copyOf(32)
    }

    fun decaps(dk: ByteArray, c: ByteArray): ByteArray {
        require(dk.size == SK_SIZE && c.size == CT_SIZE)
        val dkPke = dk.copyOf(384 * K)
        val ek = dk.copyOfRange(384 * K, 768 * K + 32)
        val h = dk.copyOfRange(768 * K + 32, 768 * K + 64)
        val z = dk.copyOfRange(768 * K + 64, SK_SIZE)
        val m = pkeDecrypt(dkPke, c)
        val g = Keccak.sha3_512(m, h)
        val kBar = Keccak.shake256(32, z, c)
        val c2 = pkeEncrypt(ek, m, g.copyOfRange(32, 64))
        // Implizite Ablehnung ohne Verzweigung
        var diff = 0
        for (i in c.indices) diff = diff or (c[i].toInt() xor c2[i].toInt())
        val mask = ((diff or -diff) shr 31)    // -1 wenn verschieden, sonst 0
        return ByteArray(32) { ((g[it].toInt() and mask.inv()) or (kBar[it].toInt() and mask)).toByte() }
    }
}
