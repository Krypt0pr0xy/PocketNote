package app.pocketnote.crypto

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.pqc.crypto.mlkem.MLKEMExtractor
import org.bouncycastle.pqc.crypto.mlkem.MLKEMGenerator
import org.bouncycastle.pqc.crypto.mlkem.MLKEMKeyGenerationParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMKeyPairGenerator
import org.bouncycastle.pqc.crypto.mlkem.MLKEMParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMPrivateKeyParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMPublicKeyParameters
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Kryptografische Bausteine: X25519, ML-KEM-768 (Post-Quanten), HKDF-SHA256, HMAC-SHA256, AES-256-GCM, Ed25519-Prüfung. */
object Crypto {
    val rnd = SecureRandom()

    fun random(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }

    fun sha256(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run { parts.forEach { update(it) }; digest() }

    fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256")); parts.forEach { update(it) }; doFinal()
    }

    fun hkdf(ikm: ByteArray, salt: ByteArray, info: String, len: Int): ByteArray {
        val g = HKDFBytesGenerator(SHA256Digest())
        g.init(HKDFParameters(ikm, salt, info.toByteArray()))
        return ByteArray(len).also { g.generateBytes(it, 0, len) }
    }

    class KeyPair(val priv: X25519PrivateKeyParameters) {
        val pub: ByteArray = priv.generatePublicKey().encoded
        fun agree(otherPub: ByteArray): ByteArray {
            require(otherPub.size == 32) { "bad key" }
            val a = X25519Agreement(); a.init(priv)
            return ByteArray(32).also { a.calculateAgreement(X25519PublicKeyParameters(otherPub, 0), it, 0) }
        }
    }

    fun x25519() = KeyPair(X25519PrivateKeyParameters(rnd))

    // ---------- ML-KEM-768 (FIPS 203, Post-Quanten-Schlüsselkapselung) ----------
    const val KEM_PK = 1184
    const val KEM_CT = 1088

    class KemPair(private val priv: MLKEMPrivateKeyParameters, val pub: ByteArray) {
        fun decaps(ct: ByteArray): ByteArray {
            require(ct.size == KEM_CT) { "bad ciphertext" }
            return MLKEMExtractor(priv).extractSecret(ct)
        }
    }

    fun mlkem(): KemPair {
        val g = MLKEMKeyPairGenerator(); g.init(MLKEMKeyGenerationParameters(rnd, MLKEMParameters.ml_kem_768))
        val kp = g.generateKeyPair()
        return KemPair(kp.private as MLKEMPrivateKeyParameters, (kp.public as MLKEMPublicKeyParameters).encoded)
    }

    /** Kapselt ein frisches Geheimnis für [pub]: (Chiffrat, gemeinsames Geheimnis). */
    fun encaps(pub: ByteArray): Pair<ByteArray, ByteArray> {
        require(pub.size == KEM_PK) { "bad kem key" }
        val e = MLKEMGenerator(rnd).generateEncapsulated(MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_768, pub))
        return e.encapsulation to e.secret
    }

    /** Ed25519-Signatur prüfen (Updates). */
    fun verifyEd25519(pub: ByteArray, msg: ByteArray, sig: ByteArray): Boolean = runCatching {
        if (pub.size != 32 || sig.size != 64) return false
        val v = Ed25519Signer(); v.init(false, Ed25519PublicKeyParameters(pub, 0)); v.update(msg, 0, msg.size)
        v.verifySignature(sig)
    }.getOrDefault(false)

    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray? = null): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            aad?.let { updateAAD(it) }
            doFinal(plain)
        }

    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray? = null): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            aad?.let { updateAAD(it) }
            doFinal(sealed)
        }

    fun eq(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)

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
        val out = java.io.ByteArrayOutputStream(); var buf = 0; var bits = 0
        for (c in clean) {
            buf = (buf shl 5) or B32.indexOf(c); bits += 5
            if (bits >= 8) { out.write((buf shr (bits - 8)) and 0xff); bits -= 8 }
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
