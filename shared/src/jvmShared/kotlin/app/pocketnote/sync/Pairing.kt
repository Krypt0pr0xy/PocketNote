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

/**
 * Kopplung eines neuen Geräts mit einem kurzen Code (8 Ziffern) per SRP-6a (Passwort-Schlüsselaustausch):
 * Wer nur mithört, kann den Code nicht durchprobieren; ein Angreifer im Netz hat genau einen Versuch
 * pro Verbindung, nach 3 Fehlversuchen wird der Code ungültig. Erst nach erfolgreichem SRP-Nachweis
 * schickt das bestehende Gerät den Tresorschlüssel, verschlüsselt mit dem SRP-Sitzungsschlüssel.
 */
object Pairing {
    val MAGIC = "PNOTE-PAIR-1".toByteArray()
    private val ID = "pocketnote".toByteArray()
    private val group = SRP6StandardGroups.rfc5054_2048

    @Serializable private data class Hello(val deviceId: String, val name: String)
    @Serializable private data class Challenge(val salt: String, val b: String)
    @Serializable private data class Proof(val a: String, val m1: String)
    @Serializable private data class Result(val ok: Boolean, val m2: String = "", val nonce: String = "", val box: String = "", val error: String = "")
    @Serializable private data class Secret(val key: String, val name: String)

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)
    private fun BigInteger.hex() = toString(16)
    private fun big(s: String) = BigInteger(s, 16)

    fun newCode(): String = (0 until 8).map { Crypto.rnd.nextInt(10) }.joinToString("")

    class Offer(val code: String, val expires: Long) { @Volatile var failures = 0 }

    /** Bestehendes Gerät: beantwortet eine Kopplungsanfrage (erste Nachricht MAGIC wurde schon gelesen). */
    fun serve(f: Framed, offer: Offer?, vault: Vault?, onJoined: (deviceId: String, name: String) -> Unit) {
        f.socket.soTimeout = 30_000
        val hello = JsonCfg.decodeFromString<Hello>(String(f.recvRaw(4096)))
        if (offer == null || vault == null || System.currentTimeMillis() > offer.expires || offer.failures >= 3) {
            f.sendRaw("{\"closed\":true}".toByteArray()); return
        }
        val salt = Crypto.random(16)
        val gen = SRP6VerifierGenerator().apply { init(group, SHA256Digest()) }
        val v = gen.generateVerifier(salt, ID, offer.code.toByteArray())
        val srv = SRP6Server().apply { init(group, v, SHA256Digest(), Crypto.rnd) }
        val bPub = srv.generateServerCredentials()
        f.sendRaw(JsonCfg.encodeToString(Challenge(b64(salt), bPub.hex())).toByteArray())
        val p = JsonCfg.decodeFromString<Proof>(String(f.recvRaw(8192)))
        val ok = runCatching { srv.calculateSecret(big(p.a)); srv.verifyClientEvidenceMessage(big(p.m1)) }.getOrDefault(false)
        if (!ok) {
            offer.failures++
            f.sendRaw(JsonCfg.encodeToString(Result(false, error = "Falscher Code")).toByteArray()); return
        }
        val m2 = srv.calculateServerEvidenceMessage()
        val k = Crypto.hkdf(srv.calculateSessionKey().toByteArray(), salt, "pocketnote pairing v1", 32)
        val nonce = Crypto.random(12)
        val box = Crypto.seal(k, nonce, JsonCfg.encodeToString(Secret(vault.key, vault.name)).toByteArray())
        f.sendRaw(JsonCfg.encodeToString(Result(true, m2.hex(), b64(nonce), b64(box))).toByteArray())
        onJoined(hello.deviceId, hello.name)
    }

    /** Neues Gerät: holt mit dem Code den Tresorschlüssel vom Gerät unter [host]:[port]. */
    fun join(host: String, port: Int, code: String, deviceId: String, deviceName: String): Vault {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 8_000)
            s.soTimeout = 30_000
            val f = Framed(s)
            f.sendRaw(MAGIC)
            f.sendRaw(JsonCfg.encodeToString(Hello(deviceId, deviceName)).toByteArray())
            val first = String(f.recvRaw(8192))
            if (first.contains("\"closed\"")) throw IOException("Kopplung auf dem anderen Gerät nicht (mehr) aktiv")
            val ch = JsonCfg.decodeFromString<Challenge>(first)
            val salt = unb64(ch.salt)
            val cli = SRP6Client().apply { init(group, SHA256Digest(), Crypto.rnd) }
            val a = cli.generateClientCredentials(salt, ID, code.filter { it.isDigit() }.toByteArray())
            cli.calculateSecret(big(ch.b))
            val m1 = cli.calculateClientEvidenceMessage()
            f.sendRaw(JsonCfg.encodeToString(Proof(a.hex(), m1.hex())).toByteArray())
            val r = JsonCfg.decodeFromString<Result>(String(f.recvRaw(16384)))
            if (!r.ok) throw IOException(r.error.ifEmpty { "Kopplung abgelehnt" })
            if (!cli.verifyServerEvidenceMessage(big(r.m2))) throw IOException("Gegenstelle konnte sich nicht ausweisen")
            val k = Crypto.hkdf(cli.calculateSessionKey().toByteArray(), salt, "pocketnote pairing v1", 32)
            val sec = JsonCfg.decodeFromString<Secret>(String(Crypto.open(k, unb64(r.nonce), unb64(r.box))))
            return Vault(sec.key, sec.name, System.currentTimeMillis())
        }
    }
}
