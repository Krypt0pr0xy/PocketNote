package app.pocketnote

import app.pocketnote.crypto.pure.AesGcm
import app.pocketnote.crypto.pure.BigNat
import app.pocketnote.crypto.pure.Curve25519
import app.pocketnote.crypto.pure.Hmac
import app.pocketnote.crypto.pure.Keccak
import app.pocketnote.crypto.pure.MlKem768
import app.pocketnote.crypto.pure.Sha256
import app.pocketnote.crypto.pure.Sha512
import app.pocketnote.crypto.pure.Srp6
import org.bouncycastle.crypto.agreement.srp.SRP6Client
import org.bouncycastle.crypto.agreement.srp.SRP6Server
import org.bouncycastle.crypto.agreement.srp.SRP6StandardGroups
import org.bouncycastle.crypto.agreement.srp.SRP6VerifierGenerator
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.digests.SHA3Digest
import org.bouncycastle.crypto.digests.SHAKEDigest
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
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
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Reine Kotlin-Krypto (für iOS) muss bitgenau mit BouncyCastle/JCA übereinstimmen. */
class PureCryptoTest {
    private val rnd = SecureRandom()
    private fun r(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }

    @Test fun sha2AndHmac() {
        for (n in listOf(0, 1, 55, 56, 63, 64, 65, 111, 112, 127, 128, 129, 1000, 10_000)) {
            val d = r(n)
            assertContentEquals(MessageDigest.getInstance("SHA-256").digest(d), Sha256.hash(d), "sha256 $n")
            assertContentEquals(MessageDigest.getInstance("SHA-512").digest(d), Sha512.hash(d), "sha512 $n")
            val k = r(if (n % 2 == 0) 32 else 100)
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(k, "HmacSHA256")) }.doFinal(d)
            assertContentEquals(mac, Hmac.sha256(k, d))
        }
        // in Stücken
        val d = r(5000); val s = Sha256(); var i = 0
        while (i < d.size) { val n = minOf(37, d.size - i); s.update(d, i, n); i += n }
        assertContentEquals(MessageDigest.getInstance("SHA-256").digest(d), s.digest())
    }

    @Test fun sha3AndShake() {
        for (n in listOf(0, 1, 71, 72, 135, 136, 137, 167, 168, 500)) {
            val d = r(n)
            fun bc(dig: org.bouncycastle.crypto.ExtendedDigest, out: Int) = ByteArray(out).also { dig.update(d, 0, d.size); if (dig is SHAKEDigest) dig.doFinal(it, 0, out) else dig.doFinal(it, 0) }
            assertContentEquals(bc(SHA3Digest(256), 32), Keccak.sha3_256(d))
            assertContentEquals(bc(SHA3Digest(512), 64), Keccak.sha3_512(d))
            assertContentEquals(bc(SHAKEDigest(256), 300), Keccak.shake256(300, d))
            assertContentEquals(bc(SHAKEDigest(128), 500), Keccak.shake128().update(d).squeeze(500))
        }
    }

    @Test fun aesGcm() {
        for (n in listOf(0, 1, 15, 16, 17, 100, 4096)) {
            val k = r(32); val iv = r(12); val p = r(n); val aad = r(n % 20)
            val jca = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, iv)); updateAAD(aad) }.doFinal(p)
            assertContentEquals(jca, AesGcm.seal(k, iv, p, aad), "seal $n")
            assertContentEquals(p, AesGcm.open(k, iv, jca, aad))
            val bad = jca.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
            assertFailsWith<Exception> { AesGcm.open(k, iv, bad, aad) }
        }
    }

    @Test fun x25519() {
        repeat(20) {
            val a = X25519PrivateKeyParameters(rnd); val b = X25519PrivateKeyParameters(rnd)
            assertContentEquals(a.generatePublicKey().encoded, Curve25519.publicKey(a.encoded))
            val bc = ByteArray(32).also { a.generateSecret(X25519PublicKeyParameters(b.generatePublicKey().encoded), it, 0) }
            assertContentEquals(bc, Curve25519.scalarMult(a.encoded, b.generatePublicKey().encoded))
        }
    }

    @Test fun ed25519Verify() {
        repeat(20) { i ->
            val sk = Ed25519PrivateKeyParameters(rnd); val pk = sk.generatePublicKey().encoded
            val msg = r(i * 13)
            val sig = Ed25519Signer().run { init(true, sk); update(msg, 0, msg.size); generateSignature() }
            assertTrue(Curve25519.verify(pk, msg, sig))
            assertFalse(Curve25519.verify(pk, msg + 1, sig))
            assertFalse(Curve25519.verify(pk, msg, sig.copyOf().also { it[3] = (it[3] + 1).toByte() }))
        }
    }

    @Test fun mlkemInterop() {
        repeat(10) {
            // BC-Schlüssel, reines Kotlin kapselt -> BC entkapselt
            val g = MLKEMKeyPairGenerator().apply { init(MLKEMKeyGenerationParameters(rnd, MLKEMParameters.ml_kem_768)) }
            val kp = g.generateKeyPair()
            val pk = (kp.public as MLKEMPublicKeyParameters).encoded
            val (ct, ss) = MlKem768.encaps(pk, ::r)
            assertContentEquals(ss, MLKEMExtractor(kp.private as MLKEMPrivateKeyParameters).extractSecret(ct))
            // Reines Kotlin erzeugt Schlüssel, BC kapselt -> reines Kotlin entkapselt
            val mine = MlKem768.keyGen(::r)
            assertEquals(MlKem768.PK_SIZE, mine.publicKey.size)
            val e = MLKEMGenerator(rnd).generateEncapsulated(MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_768, mine.publicKey))
            assertContentEquals(e.secret, MlKem768.decaps(mine.secretKey, e.encapsulation))
            // manipuliert -> implizite Ablehnung (anderes Geheimnis, wie BC)
            val bad = e.encapsulation.copyOf().also { it[10] = (it[10] + 1).toByte() }
            assertFalse(MlKem768.decaps(mine.secretKey, bad).contentEquals(e.secret))
        }
        // deterministisch: gleicher Seed wie BC -> gleicher Schlüssel
        val seed = r(64)
        var pos = 0
        val det: (Int) -> ByteArray = { n -> seed.copyOfRange(pos, pos + n).also { pos += n } }
        val mine = MlKem768.keyGen(det)
        val bcKp = MLKEMKeyPairGenerator().apply { init(MLKEMKeyGenerationParameters(object : SecureRandom() { var p = 0; override fun nextBytes(b: ByteArray) { seed.copyInto(b, 0, p, p + b.size); p += b.size } }, MLKEMParameters.ml_kem_768)) }.generateKeyPair()
        assertContentEquals((bcKp.public as MLKEMPublicKeyParameters).encoded, mine.publicKey)
    }

    @Test fun bigNatMatchesBigInteger() {
        repeat(300) { i ->
            val a = BigInteger(1 + rnd.nextInt(2100), rnd); val b = BigInteger(1 + rnd.nextInt(1100), rnd).add(BigInteger.ONE)
            val x = BigNat.fromBytes(a.toByteArray()); val y = BigNat.fromBytes(b.toByteArray())
            assertEquals(a.toString(16), x.toHex())
            assertEquals(a.multiply(b).toString(16), (x * y).toHex())
            assertEquals(a.add(b).toString(16), (x + y).toHex())
            assertEquals(a.mod(b).toString(16), (x % y).toHex(), "mod $i")
            assertEquals(a.divide(b).toString(16), x.divRem(y).first.toHex())
            if (a >= b) assertEquals(a.subtract(b).toString(16), (x - y).toHex())
            assertContentEquals(a.toByteArray(), x.toTwosComplement())
        }
        val n = Srp6.N
        repeat(5) {
            val base = BigInteger(2000, rnd); val e = BigInteger(300, rnd)
            assertEquals(base.modPow(e, BigInteger(n.toHex(), 16)).toString(16), BigNat.fromHex(base.toString(16)).modPow(BigNat.fromHex(e.toString(16)), n).toHex())
        }
    }

    @Test fun srpInteropWithBouncyCastle() {
        val grp = SRP6StandardGroups.rfc5054_2048
        assertEquals(grp.n.toString(16), Srp6.N.toHex())
        val id = "pocketnote".toByteArray()
        repeat(3) {
            val salt = r(16); val pw = "12345678".toByteArray()
            // reiner Client gegen BC-Server
            val v = SRP6VerifierGenerator().apply { init(grp, SHA256Digest()) }.generateVerifier(salt, id, pw)
            assertEquals(v.toString(16), Srp6.verifier(salt, id, pw).toHex())
            val srv = SRP6Server().apply { init(grp, v, SHA256Digest(), rnd) }
            val bPub = srv.generateServerCredentials()
            val cli = Srp6.Client(salt, id, pw, ::r)
            cli.calculateSecret(BigNat.fromHex(bPub.toString(16)))
            val m1 = cli.clientEvidence()
            srv.calculateSecret(BigInteger(cli.pubA.toHex(), 16))
            assertTrue(srv.verifyClientEvidenceMessage(BigInteger(m1.toHex(), 16)))
            assertTrue(cli.verifyServer(BigNat.fromHex(srv.calculateServerEvidenceMessage().toString(16))))
            assertContentEquals(srv.calculateSessionKey().toByteArray(), cli.sessionKey().toTwosComplement())
            // BC-Client gegen reinen Server
            val s2 = Srp6.Server(Srp6.verifier(salt, id, pw), ::r)
            val c2 = SRP6Client().apply { init(grp, SHA256Digest(), rnd) }
            val a = c2.generateClientCredentials(salt, id, pw)
            c2.calculateSecret(BigInteger(s2.pubB.toHex(), 16))
            val cm1 = c2.calculateClientEvidenceMessage()
            s2.calculateSecret(BigNat.fromHex(a.toString(16)))
            assertTrue(s2.verifyClient(BigNat.fromHex(cm1.toString(16))))
            assertTrue(c2.verifyServerEvidenceMessage(BigInteger(s2.serverEvidence().toHex(), 16)))
            assertContentEquals(c2.calculateSessionKey().toByteArray(), s2.sessionKey().toTwosComplement())
            // falsches Passwort
            val s3 = Srp6.Server(Srp6.verifier(salt, id, pw), ::r)
            val c3 = Srp6.Client(salt, id, "87654321".toByteArray(), ::r)
            c3.calculateSecret(s3.pubB); s3.calculateSecret(c3.pubA)
            assertFalse(s3.verifyClient(c3.clientEvidence()))
        }
    }
}
