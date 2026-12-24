package app.pocketnote.crypto.pure

/**
 * SRP-6a mit SHA-256 und der 2048-Bit-Gruppe aus RFC 5054, rechnet genau wie BouncyCastle
 * (SRP6Client/SRP6Server), damit alle Geräte zusammenpassen.
 */
object Srp6 {
    val N = BigNat.fromHex(
        "ac6bdb41324a9a9bf166de5e1389582faf72b6651987ee07fc3192943db56050a37329cbb4a099ed8193e0757767a13dd52312ab4b03310dcd7f48a9da04fd50e8083969edb767b0cf6095179a163ab3661a05fbd5faaae82918a9962f0b93b855f97993ec975eeaa80d740adbf4ff747359d041d5c33ea71d281e446b14773bca97b43a23fb801676bd207a436c6481f1d2b9078717461a5b9d32e688f87748544523b524b0d57d5ea77a2775d2ecfa032cfbdbf52fb3786160279004e57ae6af874e7303ce53299ccc041c7bc308d82a5698f3a8d0c38271ae35f8e9dbfbb694b5c803d89f7ae435de236d525f54759b65e372fcd68ef20fa7111f9e4aff73",
    )
    val g = BigNat.of(2)
    private val padLen = (N.bitLength() + 7) / 8

    private fun pad(x: BigNat) = x.toBytes(padLen)
    private fun h(vararg p: ByteArray) = BigNat.fromBytes(Sha256.hash(*p))

    private val k = h(pad(N), pad(g))

    fun x(salt: ByteArray, identity: ByteArray, password: ByteArray): BigNat {
        val inner = Sha256.hash(identity, byteArrayOf(':'.code.toByte()), password)
        return h(salt, inner)
    }

    fun verifier(salt: ByteArray, identity: ByteArray, password: ByteArray) = g.modPow(x(salt, identity, password), N)

    /** Zufälliger privater Wert mit 256 Bit (wie BouncyCastle: mindestens 2^255). */
    private fun privateValue(random: (Int) -> ByteArray): BigNat {
        val b = random(32); b[0] = (b[0].toInt() or 0x80).toByte()
        return BigNat.fromBytes(b)
    }

    private fun validate(v: BigNat): BigNat { val r = v % N; require(!r.isZero) { "ungültiger öffentlicher Wert" }; return r }

    private fun m1(a: BigNat, b: BigNat, s: BigNat) = h(pad(a), pad(b), pad(s))
    private fun m2(a: BigNat, m1: BigNat, s: BigNat) = h(pad(a), pad(m1), pad(s))

    class Server(private val v: BigNat, random: (Int) -> ByteArray) {
        private val b = privateValue(random)
        val pubB: BigNat = ((k * v) % N + g.modPow(b, N)) % N
        private var a: BigNat? = null
        private var s: BigNat? = null
        private var m1: BigNat? = null

        /** Client-Wert A übernehmen, dann [verifyClient]. */
        fun calculateSecret(clientA: BigNat) {
            val av = validate(clientA)
            val u = h(pad(av), pad(pubB))
            a = av; s = ((v.modPow(u, N) * av) % N).modPow(b, N)
        }

        fun verifyClient(clientM1: BigNat): Boolean {
            val ok = m1(a!!, pubB, s!!) == clientM1
            if (ok) m1 = clientM1
            return ok
        }

        fun serverEvidence(): BigNat = m2(a!!, m1 ?: error("Client nicht geprüft"), s!!)
        fun sessionKey(): BigNat { m1 ?: error("Client nicht geprüft"); return h(pad(s!!)) }
    }

    class Client(salt: ByteArray, identity: ByteArray, password: ByteArray, random: (Int) -> ByteArray) {
        private val x = x(salt, identity, password)
        private val a = privateValue(random)
        val pubA: BigNat = g.modPow(a, N)
        private var s: BigNat? = null
        private var b: BigNat? = null
        private var m1: BigNat? = null

        fun calculateSecret(serverB: BigNat) {
            val bv = validate(serverB)
            val u = h(pad(pubA), pad(bv))
            val tmp = (g.modPow(x, N) * k) % N
            val base = (bv + N - tmp) % N
            b = bv; s = base.modPow(u * x + a, N)
        }

        fun clientEvidence(): BigNat = m1(pubA, b!!, s!!).also { m1 = it }
        fun verifyServer(m2: BigNat): Boolean = m2(pubA, m1 ?: clientEvidence(), s!!) == m2
        fun sessionKey(): BigNat = h(pad(s!!))
    }
}
