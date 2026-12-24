package app.pocketnote.crypto

import app.pocketnote.crypto.pure.AesGcm
import app.pocketnote.crypto.pure.Curve25519
import app.pocketnote.crypto.pure.Hmac
import app.pocketnote.crypto.pure.MlKem768
import app.pocketnote.crypto.pure.Sha256

/** Kryptografische Grundfunktionen einer Plattform. */
interface CryptoBackend {
    fun random(n: Int): ByteArray
    fun sha256(parts: Array<out ByteArray>): ByteArray
    fun hmac(key: ByteArray, parts: Array<out ByteArray>): ByteArray
    /** (privat, öffentlich), je 32 Byte. */
    fun x25519Generate(): Pair<ByteArray, ByteArray>
    fun x25519Agree(priv: ByteArray, pub: ByteArray): ByteArray
    /** (öffentlich, privat) – privat in einem Format, das nur dieses Backend versteht. */
    fun mlkemGenerate(): Pair<ByteArray, Any>
    fun mlkemEncaps(pub: ByteArray): Pair<ByteArray, ByteArray>
    fun mlkemDecaps(priv: Any, ct: ByteArray): ByteArray
    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray?): ByteArray
    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray?): ByteArray
    fun verifyEd25519(pub: ByteArray, msg: ByteArray, sig: ByteArray): Boolean
}

/** Reines Kotlin (iPhone; auf dem PC nur zum Testen). Nur der Zufall kommt vom System. */
class PureBackend(private val rnd: (Int) -> ByteArray) : CryptoBackend {
    override fun random(n: Int) = rnd(n)
    override fun sha256(parts: Array<out ByteArray>) = Sha256.hash(*parts)
    override fun hmac(key: ByteArray, parts: Array<out ByteArray>) = Hmac.sha256(key, *parts)
    override fun x25519Generate(): Pair<ByteArray, ByteArray> { val k = rnd(32); return k to Curve25519.publicKey(k) }
    override fun x25519Agree(priv: ByteArray, pub: ByteArray): ByteArray {
        val s = Curve25519.scalarMult(priv, pub)
        if (s.all { it == 0.toByte() }) throw IllegalStateException("X25519 agreement failed")
        return s
    }
    override fun mlkemGenerate(): Pair<ByteArray, Any> { val kp = MlKem768.keyGen(rnd); return kp.publicKey to kp.secretKey }
    override fun mlkemEncaps(pub: ByteArray) = MlKem768.encaps(pub, rnd)
    override fun mlkemDecaps(priv: Any, ct: ByteArray) = MlKem768.decaps(priv as ByteArray, ct)
    override fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray?) = AesGcm.seal(key, nonce, plain, aad ?: ByteArray(0))
    override fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray?) = AesGcm.open(key, nonce, sealed, aad ?: ByteArray(0))
    override fun verifyEd25519(pub: ByteArray, msg: ByteArray, sig: ByteArray) = Curve25519.verify(pub, msg, sig)
}

expect fun defaultCryptoBackend(): CryptoBackend

/** Kryptografische Bausteine: X25519, ML-KEM-768 (Post-Quanten), HKDF-SHA256, HMAC-SHA256, AES-256-GCM, Ed25519-Prüfung. */
object Crypto {
    var backend: CryptoBackend = defaultCryptoBackend()

    fun random(n: Int) = backend.random(n)

    /** Gleichverteilte Zufallszahl in [0, bound). */
    fun randomInt(bound: Int): Int {
        require(bound > 0)
        val limit = (0x7fffffff / bound) * bound
        while (true) {
            val b = random(4)
            val v = (((b[0].toInt() and 0x7f) shl 24) or ((b[1].toInt() and 0xff) shl 16) or ((b[2].toInt() and 0xff) shl 8) or (b[3].toInt() and 0xff))
            if (v < limit) return v % bound
        }
    }

    fun sha256(vararg parts: ByteArray): ByteArray = backend.sha256(parts)

    fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray = backend.hmac(key, parts)

    /** HKDF-SHA256 (RFC 5869). */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: String, len: Int): ByteArray {
        val prk = hmac(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
        val out = ByteArray(len); var t = ByteArray(0); var pos = 0; var i = 1
        val inf = info.encodeToByteArray()
        while (pos < len) {
            t = hmac(prk, t, inf, byteArrayOf(i.toByte()))
            val n = minOf(t.size, len - pos); t.copyInto(out, pos, 0, n); pos += n; i++
        }
        return out
    }

    class KeyPair internal constructor(private val priv: ByteArray, val pub: ByteArray) {
        fun agree(otherPub: ByteArray): ByteArray {
            require(otherPub.size == 32) { "bad key" }
            return backend.x25519Agree(priv, otherPub)
        }
    }

    fun x25519(): KeyPair { val (k, p) = backend.x25519Generate(); return KeyPair(k, p) }

    // ---------- ML-KEM-768 (FIPS 203, Post-Quanten-Schlüsselkapselung) ----------
    const val KEM_PK = 1184
    const val KEM_CT = 1088

    class KemPair internal constructor(private val priv: Any, val pub: ByteArray) {
        fun decaps(ct: ByteArray): ByteArray {
            require(ct.size == KEM_CT) { "bad ciphertext" }
            return backend.mlkemDecaps(priv, ct)
        }
    }

    fun mlkem(): KemPair { val (p, k) = backend.mlkemGenerate(); return KemPair(k, p) }

    /** Kapselt ein frisches Geheimnis für [pub]: (Chiffrat, gemeinsames Geheimnis). */
    fun encaps(pub: ByteArray): Pair<ByteArray, ByteArray> {
        require(pub.size == KEM_PK) { "bad kem key" }
        return backend.mlkemEncaps(pub)
    }

    /** Ed25519-Signatur prüfen (Updates). */
    fun verifyEd25519(pub: ByteArray, msg: ByteArray, sig: ByteArray): Boolean =
        runCatching { pub.size == 32 && sig.size == 64 && backend.verifyEd25519(pub, msg, sig) }.getOrDefault(false)

    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray? = null): ByteArray = backend.seal(key, nonce, plain, aad)

    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray? = null): ByteArray = backend.open(key, nonce, sealed, aad)

    fun eq(a: ByteArray, b: ByteArray) = AesGcm.ctEquals(a, b)

    // ---------- Wiederherstellungsschlüssel (Base32, in 4er-Gruppen) ----------
    private const val B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun toBase32(b: ByteArray): String {
        val sb = StringBuilder(); var buf = 0; var bits = 0
        for (x in b) {
            buf = (buf shl 8) or (x.toInt() and 0xff); bits += 8
            while (bits >= 5) { sb.append(B32[(buf shr (bits - 5)) and 31]); bits -= 5 }
        }
        if (bits > 0) sb.append(B32[(buf shl (5 - bits)) and 31])
        return sb.toString()
    }

    fun fromBase32(s: String): ByteArray {
        val clean = s.uppercase().filter { it in B32 }
        val out = ArrayList<Byte>(); var buf = 0; var bits = 0
        for (c in clean) {
            buf = (buf shl 5) or B32.indexOf(c); bits += 5
            if (bits >= 8) { out += ((buf shr (bits - 8)) and 0xff).toByte(); bits -= 8 }
        }
        return out.toByteArray()
    }

    /** 32-Byte-Schlüssel + 2 Prüfbytes als lesbare Gruppen, z. B. "ABCD-EFGH-…". */
    fun recoveryCode(key: ByteArray): String {
        val chk = sha256(key).copyOf(2)
        return toBase32(key + chk).chunked(4).joinToString("-")
    }

    /** Umkehrung von [recoveryCode], null wenn Tippfehler (Prüfsumme falsch). */
    fun parseRecoveryCode(code: String): ByteArray? {
        val b = fromBase32(code)
        if (b.size < 34) return null
        val key = b.copyOf(32); val chk = b.copyOfRange(32, 34)
        return if (eq(sha256(key).copyOf(2), chk)) key else null
    }
}
