package app.pocketnote.sync

import app.pocketnote.crypto.Crypto
import app.pocketnote.data.JsonCfg
import app.pocketnote.data.Vault
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import app.pocketnote.crypto.pure.BigNat
import app.pocketnote.crypto.pure.Srp6
import app.pocketnote.platform.NetException
import app.pocketnote.platform.b64
import app.pocketnote.platform.newUuid
import app.pocketnote.platform.nowMs
import app.pocketnote.platform.tcpConnect
import app.pocketnote.platform.unb64
import kotlin.concurrent.Volatile
import kotlinx.atomicfu.atomic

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
    val MAGIC = "PNOTE-PAIR-2".encodeToByteArray()
    private val OLD_MAGIC = "PNOTE-PAIR-1".encodeToByteArray()
    private val ID = "pocketnote".encodeToByteArray()
    const val MAX_FAILURES = 3

    @Serializable private data class Hello(val deviceId: String, val name: String, val kem: String, val qr: Boolean = false)
    @Serializable private data class Challenge(val salt: String, val b: String, val kemCt: String)
    @Serializable private data class Proof(val a: String, val m1: String, val qrProof: String = "")
    @Serializable private data class Result(val ok: Boolean, val m2: String = "", val nonce: String = "", val box: String = "", val error: String = "")
    @Serializable private data class Secret(val key: String, val name: String)

    private fun BigNat.hex() = toHex()
    private fun big(s: String) = BigNat.fromHex(s)
    private val rnd: (Int) -> ByteArray = { Crypto.random(it) }

    fun isOldProtocol(first: ByteArray) = first.contentEquals(OLD_MAGIC)

    fun newCode(): String = (0 until 8).map { Crypto.randomInt(10) }.joinToString("")

    /** Aktive Einladung: Code (angezeigt), QR-Geheimnis (nur im QR-Code), zufällige Kopplungs-ID für die Ankündigung. */
    class Offer(val code: String, val expires: Long, val qrSecret: ByteArray = Crypto.random(32), val offerId: String = newUuid()) {
        val attempts = atomic(0)
        val busy = atomic(false)
        @Volatile var used = false
        fun active() = !used && nowMs() < expires && attempts.value < MAX_FAILURES
    }

    private fun qrProof(qs: ByteArray, transcript: ByteArray) = Crypto.hmac(qs, "pocketnote qr v2".encodeToByteArray(), transcript)

    private fun pairKey(srpK: BigNat, kemSs: ByteArray, qs: ByteArray?, salt: ByteArray, transcript: ByteArray): ByteArray {
        val ikm = srpK.toTwosComplement() + kemSs + (qs ?: ByteArray(0))
        return Crypto.hkdf(ikm, Crypto.sha256(salt, transcript), "pocketnote pairing v2", 32)
    }

    /** Bestehendes Gerät: beantwortet eine Kopplungsanfrage (erste Nachricht MAGIC wurde schon gelesen). */
    fun serve(f: Framed, offer: Offer?, vault: Vault?, onJoined: (deviceId: String, name: String) -> Unit) {
        f.socket.soTimeout = 30_000
        val helloRaw = f.recvRaw(4096)
        val hello = JsonCfg.decodeFromString<Hello>((helloRaw).decodeToString())
        // Nur eine Kopplung gleichzeitig; jeder Versuch zählt sofort (keine parallelen Rateversuche)
        if (offer == null || vault == null || !offer.active() || !offer.busy.compareAndSet(false, true)) {
            f.sendRaw("{\"closed\":true}".encodeToByteArray()); return
        }
        try {
            if (offer.attempts.incrementAndGet() > MAX_FAILURES) { f.sendRaw("{\"closed\":true}".encodeToByteArray()); return }
            val salt = Crypto.random(16)
            val v = Srp6.verifier(salt, ID, offer.code.encodeToByteArray())
            val srv = Srp6.Server(v, rnd)
            val bPub = srv.pubB
            val (kemCt, kemSs) = Crypto.encaps(unb64(hello.kem))
            val challengeRaw = JsonCfg.encodeToString(Challenge(b64(salt), bPub.hex(), b64(kemCt))).encodeToByteArray()
            f.sendRaw(challengeRaw)
            val p = JsonCfg.decodeFromString<Proof>((f.recvRaw(8192)).decodeToString())
            val transcript = Crypto.sha256(MAGIC, helloRaw, challengeRaw)
            val srpOk = runCatching { srv.calculateSecret(big(p.a)); srv.verifyClient(big(p.m1)) }.getOrDefault(false)
            val qrOk = !hello.qr || runCatching { Crypto.eq(unb64(p.qrProof), qrProof(offer.qrSecret, transcript)) }.getOrDefault(false)
            if (!srpOk || !qrOk) {
                f.sendRaw(JsonCfg.encodeToString(Result(false, error = "Falscher Code")).encodeToByteArray()); return
            }
            val m2 = srv.serverEvidence()
            val k = pairKey(srv.sessionKey(), kemSs, if (hello.qr) offer.qrSecret else null, salt, transcript)
            val nonce = Crypto.random(12)
            val box = Crypto.seal(k, nonce, JsonCfg.encodeToString(Secret(vault.key, vault.name)).encodeToByteArray(), transcript)
            offer.used = true
            f.sendRaw(JsonCfg.encodeToString(Result(true, m2.hex(), b64(nonce), b64(box))).encodeToByteArray())
            onJoined(hello.deviceId.take(64), hello.name.take(60))
        } finally { offer.busy.value = false }
    }

    /** Neues Gerät: holt mit dem Code (und ggf. dem QR-Geheimnis) den Tresorschlüssel vom Gerät unter [host]:[port]. */
    fun join(host: String, port: Int, code: String, deviceId: String, deviceName: String, qrSecret: ByteArray? = null): Vault {
        tcpConnect(host, port, 8_000).use { s ->
            s.soTimeout = 30_000
            val f = Framed(s)
            val kem = Crypto.mlkem()
            f.sendRaw(MAGIC)
            val helloRaw = JsonCfg.encodeToString(Hello(deviceId, deviceName, b64(kem.pub), qrSecret != null)).encodeToByteArray()
            f.sendRaw(helloRaw)
            val challengeRaw = f.recvRaw(8192)
            val first = (challengeRaw).decodeToString()
            if (first.contains("\"closed\"")) throw NetException("Kopplung auf dem anderen Gerät nicht (mehr) aktiv")
            val ch = JsonCfg.decodeFromString<Challenge>(first)
            val salt = unb64(ch.salt)
            val kemSs = kem.decaps(unb64(ch.kemCt))
            val transcript = Crypto.sha256(MAGIC, helloRaw, challengeRaw)
            val cli = Srp6.Client(salt, ID, code.filter { it.isDigit() }.encodeToByteArray(), rnd)
            val a = cli.pubA
            cli.calculateSecret(big(ch.b))
            val m1 = cli.clientEvidence()
            val qp = qrSecret?.let { b64(qrProof(it, transcript)) } ?: ""
            f.sendRaw(JsonCfg.encodeToString(Proof(a.hex(), m1.hex(), qp)).encodeToByteArray())
            val r = JsonCfg.decodeFromString<Result>((f.recvRaw(16384)).decodeToString())
            if (!r.ok) throw NetException(r.error.ifEmpty { "Kopplung abgelehnt" })
            if (!cli.verifyServer(big(r.m2))) throw NetException("Gegenstelle konnte sich nicht ausweisen")
            val k = pairKey(cli.sessionKey(), kemSs, qrSecret, salt, transcript)
            val sec = JsonCfg.decodeFromString<Secret>(Crypto.open(k, unb64(r.nonce), unb64(r.box), transcript).decodeToString())
            val key = unb64(sec.key)
            if (key.size != 32) throw NetException("ungültiger Tresorschlüssel")
            return Vault(sec.key, sec.name, nowMs())
        }
    }
}
