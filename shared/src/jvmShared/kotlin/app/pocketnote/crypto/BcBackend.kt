package app.pocketnote.crypto

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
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

/** Android und PC: BouncyCastle + JCA. */
object BcBackend : CryptoBackend {
    val rnd = SecureRandom()
    override fun random(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }
    override fun sha256(parts: Array<out ByteArray>): ByteArray = MessageDigest.getInstance("SHA-256").run { parts.forEach { update(it) }; digest() }
    override fun hmac(key: ByteArray, parts: Array<out ByteArray>): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(if (key.isEmpty()) ByteArray(32) else key, "HmacSHA256")); parts.forEach { update(it) }; doFinal()
    }
    override fun x25519Generate(): Pair<ByteArray, ByteArray> { val k = X25519PrivateKeyParameters(rnd); return k.encoded to k.generatePublicKey().encoded }
    override fun x25519Agree(priv: ByteArray, pub: ByteArray): ByteArray {
        val a = X25519Agreement(); a.init(X25519PrivateKeyParameters(priv, 0))
        return ByteArray(32).also { a.calculateAgreement(X25519PublicKeyParameters(pub, 0), it, 0) }
    }
    override fun mlkemGenerate(): Pair<ByteArray, Any> {
        val g = MLKEMKeyPairGenerator(); g.init(MLKEMKeyGenerationParameters(rnd, MLKEMParameters.ml_kem_768))
        val kp = g.generateKeyPair()
        return (kp.public as MLKEMPublicKeyParameters).encoded to kp.private
    }
    override fun mlkemEncaps(pub: ByteArray): Pair<ByteArray, ByteArray> {
        val e = MLKEMGenerator(rnd).generateEncapsulated(MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_768, pub))
        return e.encapsulation to e.secret
    }
    override fun mlkemDecaps(priv: Any, ct: ByteArray): ByteArray = MLKEMExtractor(priv as MLKEMPrivateKeyParameters).extractSecret(ct)
    override fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray?): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)); aad?.let { updateAAD(it) }; doFinal(plain)
    }
    override fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray?): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)); aad?.let { updateAAD(it) }; doFinal(sealed)
    }
    override fun verifyEd25519(pub: ByteArray, msg: ByteArray, sig: ByteArray): Boolean {
        val v = Ed25519Signer(); v.init(false, Ed25519PublicKeyParameters(pub, 0)); v.update(msg, 0, msg.size)
        return v.verifySignature(sig)
    }
}

actual fun defaultCryptoBackend(): CryptoBackend = BcBackend
