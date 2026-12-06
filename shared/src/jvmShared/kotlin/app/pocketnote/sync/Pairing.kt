package app.pocketnote.sync

import app.pocketnote.crypto.Crypto
import app.pocketnote.data.JsonCfg
import app.pocketnote.data.Vault
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import org.bouncycastle.crypto.agreement.srp.SRP6Client
import org.bouncycastle.crypto.agreement.srp.SRP6Server
import org.bouncycastle.crypto.agreement.srp.SRP6StandardGroups
import org.bouncycastle.crypto.agreement.srp.SRP6VerifierGenerator
import org.bouncycastle.crypto.digests.SHA256Digest
import java.io.IOException
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Kopplung eines neuen Geräts (Protokoll v2, hybrid post-quanten-sicher).
 *
 * - SRP-6a mit dem 8-stelligen Code (Passwort-Schlüsselaustausch): wer nur mithört, kann den Code nicht
 *   offline durchprobieren; ein aktiver Angreifer hat pro Verbindung genau einen Versuch, insgesamt 3,
 *   danach wird der Code ungültig. Es läuft immer nur eine Kopplung gleichzeitig.
 * - ML-KEM-768: das neue Gerät schickt einen frischen KEM-Schlüssel, das bestehende ein Chiffrat. Der
 *   Tresorschlüssel wird mit HKDF(SRP-Schlüssel ‖ ML-KEM-Geheimnis ‖ QR-Geheimnis) verschlüsselt, ein
 *   späterer Quantenrechner kann mitgeschnittene Kopplungen also nicht entschlüsseln.
 * - QR-Code: enthält zusätzlich ein 256-Bit-Zufallsgeheimnis, das nie über das Netz geht. Das neue Gerät
 *   beweist per HMAC, dass es den QR-Code gesehen hat; das Geheimnis fließt in den Schlüssel ein.
 * Erst nach erfolgreichem Nachweis beider Seiten wird der Tresorschlüssel übertragen.
 */
object Pairing {
    val MAGIC = "PNOTE-PAIR-2".toByteArray()
    private val OLD_MAGIC = "PNOTE-PAIR-1".toByteArray()
    private val ID = "pocketnote".toByteArray()
    private val group = SRP6StandardGroups.rfc5054_2048
    const val MAX_FAILURES = 3

    @Serializable private data class Hello(val deviceId: String, val name: String, val kem: String, val qr: Boolean = false)
    @Serializable private data class Challenge(val salt: String, val b: String, val kemCt: String)
    @Serializable private data class Proof(val a: String, val m1: String, val qrProof: String = "")
    @Serializable private data class Result(val ok: Boolean, val m2: String = "", val nonce: String = "", val box: String = "", val error: String = "")
    @Serializable private data class Secret(val key: String, val name: String)

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)
    private fun BigInteger.hex() = toString(16)
    private fun big(s: String) = BigInteger(s, 16)

    fun isOldProtocol(first: ByteArray) = first.contentEquals(OLD_MAGIC)

    fun newCode(): String = (0 until 8).map { Crypto.rnd.nextInt(10) }.joinToString("")

    /** Aktive Einladung: Code (angezeigt), QR-Geheimnis (nur im QR-Code), zufällige Kopplungs-ID für die Ankündigung. */
    class Offer(val code: String, val expires: Long, val qrSecret: ByteArray = Crypto.random(32), val offerId: String = java.util.UUID.randomUUID().toString()) {
        val attempts = AtomicInteger(0)
        val busy = AtomicBoolean(false)
        @Volatile var used = false
        fun active() = !used && System.currentTimeMillis() < expires && attempts.get() < MAX_FAILURES
    }

    private fun qrProof(qs: ByteArray, transcript: ByteArray) = Crypto.hmac(qs, "pocketnote qr v2".toByteArray(), transcript)

    private fun pairKey(srpK: BigInteger, kemSs: ByteArray, qs: ByteArray?, salt: ByteArray, transcript: ByteArray): ByteArray {
        val ikm = srpK.toByteArray() + kemSs + (qs ?: ByteArray(0))
        return Crypto.hkdf(ikm, Crypto.sha256(salt, transcript), "pocketnote pairing v2", 32)
    }

    /** Bestehendes Gerät: beantwortet eine Kopplungsanfrage (erste Nachricht MAGIC wurde schon gelesen). */
    fun serve(f: Framed, offer: Offer?, vault: Vault?, onJoined: (deviceId: String, name: String) -> Unit) {
        f.socket.soTimeout = 30_000
        val helloRaw = f.recvRaw(4096)
        val hello = JsonCfg.decodeFromString<Hello>(String(helloRaw))
        // Nur eine Kopplung gleichzeitig; jeder Versuch zählt sofort (keine parallelen Rateversuche)
        if (offer == null || vault == null || !offer.active() || !offer.busy.compareAndSet(false, true)) {
            f.sendRaw("{\"closed\":true}".toByteArray()); return
        }
        try {
            if (offer.attempts.incrementAndGet() > MAX_FAILURES) { f.sendRaw("{\"closed\":true}".toByteArray()); return }
            val salt = Crypto.random(16)
            val gen = SRP6VerifierGenerator().apply { init(group, SHA256Digest()) }
            val v = gen.generateVerifier(salt, ID, offer.code.toByteArray())
            val srv = SRP6Server().apply { init(group, v, SHA256Digest(), Crypto.rnd) }
            val bPub = srv.generateServerCredentials()
            val (kemCt, kemSs) = Crypto.encaps(unb64(hello.kem))
            val challengeRaw = JsonCfg.encodeToString(Challenge(b64(salt), bPub.hex(), b64(kemCt))).toByteArray()
            f.sendRaw(challengeRaw)
            val p = JsonCfg.decodeFromString<Proof>(String(f.recvRaw(8192)))
            val transcript = Crypto.sha256(MAGIC, helloRaw, challengeRaw)
            val srpOk = runCatching { srv.calculateSecret(big(p.a)); srv.verifyClientEvidenceMessage(big(p.m1)) }.getOrDefault(false)
            val qrOk = !hello.qr || runCatching { Crypto.eq(unb64(p.qrProof), qrProof(offer.qrSecret, transcript)) }.getOrDefault(false)
            if (!srpOk || !qrOk) {
                f.sendRaw(JsonCfg.encodeToString(Result(false, error = "Falscher Code")).toByteArray()); return
            }
            val m2 = srv.calculateServerEvidenceMessage()
            val k = pairKey(srv.calculateSessionKey(), kemSs, if (hello.qr) offer.qrSecret else null, salt, transcript)
            val nonce = Crypto.random(12)
            val box = Crypto.seal(k, nonce, JsonCfg.encodeToString(Secret(vault.key, vault.name)).toByteArray(), transcript)
            offer.used = true
            f.sendRaw(JsonCfg.encodeToString(Result(true, m2.hex(), b64(nonce), b64(box))).toByteArray())
            onJoined(hello.deviceId.take(64), hello.name.take(60))
        } finally { offer.busy.set(false) }
    }

    /** Neues Gerät: holt mit dem Code (und ggf. dem QR-Geheimnis) den Tresorschlüssel vom Gerät unter [host]:[port]. */
    fun join(host: String, port: Int, code: String, deviceId: String, deviceName: String, qrSecret: ByteArray? = null): Vault {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 8_000)
            s.soTimeout = 30_000
            val f = Framed(s)
            val kem = Crypto.mlkem()
            f.sendRaw(MAGIC)
            val helloRaw = JsonCfg.encodeToString(Hello(deviceId, deviceName, b64(kem.pub), qrSecret != null)).toByteArray()
            f.sendRaw(helloRaw)
            val challengeRaw = f.recvRaw(8192)
            val first = String(challengeRaw)
            if (first.contains("\"closed\"")) throw IOException("Kopplung auf dem anderen Gerät nicht (mehr) aktiv")
            val ch = JsonCfg.decodeFromString<Challenge>(first)
            val salt = unb64(ch.salt)
            val kemSs = kem.decaps(unb64(ch.kemCt))
            val transcript = Crypto.sha256(MAGIC, helloRaw, challengeRaw)
            val cli = SRP6Client().apply { init(group, SHA256Digest(), Crypto.rnd) }
            val a = cli.generateClientCredentials(salt, ID, code.filter { it.isDigit() }.toByteArray())
            cli.calculateSecret(big(ch.b))
            val m1 = cli.calculateClientEvidenceMessage()
            val qp = qrSecret?.let { b64(qrProof(it, transcript)) } ?: ""
            f.sendRaw(JsonCfg.encodeToString(Proof(a.hex(), m1.hex(), qp)).toByteArray())
            val r = JsonCfg.decodeFromString<Result>(String(f.recvRaw(16384)))
            if (!r.ok) throw IOException(r.error.ifEmpty { "Kopplung abgelehnt" })
            if (!cli.verifyServerEvidenceMessage(big(r.m2))) throw IOException("Gegenstelle konnte sich nicht ausweisen")
            val k = pairKey(cli.calculateSessionKey(), kemSs, qrSecret, salt, transcript)
            val sec = JsonCfg.decodeFromString<Secret>(String(Crypto.open(k, unb64(r.nonce), unb64(r.box), transcript)))
            val key = unb64(sec.key)
            if (key.size != 32) throw IOException("ungültiger Tresorschlüssel")
            return Vault(sec.key, sec.name, System.currentTimeMillis())
        }
    }
}
