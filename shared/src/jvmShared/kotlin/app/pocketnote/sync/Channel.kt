package app.pocketnote.sync

import app.pocketnote.crypto.Crypto
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Socket
import java.nio.ByteBuffer

/** Nachrichten mit Längenpräfix über TCP. */
open class Framed(val socket: Socket) : AutoCloseable {
    protected val inp = DataInputStream(socket.getInputStream().buffered())
    protected val out = DataOutputStream(socket.getOutputStream().buffered())

    fun sendRaw(b: ByteArray) { out.writeInt(b.size); out.write(b); out.flush() }

    fun recvRaw(max: Int = MAX_FRAME): ByteArray {
        val n = inp.readInt()
        if (n < 0 || n > max) throw IOException("frame too large")
        return ByteArray(n).also { inp.readFully(it) }
    }

    override fun close() { runCatching { socket.close() } }

    companion object { const val MAX_FRAME = 32 * 1024 * 1024 }
}

/**
 * Verschlüsselter Kanal zwischen zwei Geräten desselben Tresors.
 *
 * Handshake (ähnlich Noise NNpsk / Reticulum-Links): beide Seiten schicken einen frischen
 * X25519-Schlüssel und eine Zufallszahl. Aus dem gemeinsamen X25519-Geheimnis UND dem Tresorschlüssel
 * werden mit HKDF die Sitzungsschlüssel abgeleitet. Danach beweist jede Seite mit einem HMAC über das
 * gesamte Protokoll, dass sie den Tresorschlüssel kennt. Ein Gerät einer anderen Person (anderer
 * Schlüssel) scheitert hier und es wird nichts übertragen. Jede Sitzung hat neue Schlüssel
 * (Forward Secrecy); alle Daten danach sind mit AES-256-GCM verschlüsselt und authentisiert.
 */
class SecureChannel private constructor(private val f: Framed, private val txKey: ByteArray, private val rxKey: ByteArray) : AutoCloseable {
    val socket: Socket get() = f.socket
    private var txCtr = 0L
    private var rxCtr = 0L

    private fun nonce(c: Long) = ByteBuffer.allocate(12).putInt(0).putLong(c).array()

    fun send(plain: ByteArray) = synchronized(this) { f.sendRaw(Crypto.seal(txKey, nonce(txCtr++), plain)) }

    override fun close() = f.close()

    fun recv(): ByteArray = Crypto.open(rxKey, nonce(rxCtr++), f.recvRaw())

    fun sendText(s: String) = send(s.toByteArray())
    fun recvText() = String(recv())

    class AuthException : IOException("Gerät gehört nicht zum selben Tresor")

    companion object {
        val MAGIC = "PNOTE-SYNC-1".toByteArray()

        /** [initiator]: wir haben die Verbindung aufgebaut. [f]/[first]: bereits gelesene erste Nachricht (Antwortender). */
        fun handshake(socket: Socket, vaultKey: ByteArray, initiator: Boolean, f: Framed = Framed(socket), first: ByteArray? = null): SecureChannel {
            socket.soTimeout = 15_000
            val eph = Crypto.x25519()
            val myNonce = Crypto.random(16)
            val mine = MAGIC + eph.pub + myNonce
            val theirs: ByteArray
            if (initiator) { f.sendRaw(mine); theirs = f.recvRaw(256) } else { theirs = first ?: f.recvRaw(256); f.sendRaw(mine) }
            if (theirs.size != MAGIC.size + 48 || !theirs.copyOf(MAGIC.size).contentEquals(MAGIC)) throw IOException("kein PocketNote-Gerät")
            val theirPub = theirs.copyOfRange(MAGIC.size, MAGIC.size + 32)
            val transcript = if (initiator) mine + theirs else theirs + mine
            val shared = eph.agree(theirPub)
            val okm = Crypto.hkdf(shared, Crypto.sha256(vaultKey, transcript), "pocketnote session v1", 128)
            val kI = okm.copyOfRange(0, 32); val kR = okm.copyOfRange(32, 64)
            val cI = okm.copyOfRange(64, 96); val cR = okm.copyOfRange(96, 128)
            val myProof = Crypto.hmac(if (initiator) cI else cR, transcript)
            val expected = Crypto.hmac(if (initiator) cR else cI, transcript)
            // Der Initiator beweist zuerst; der Antwortende verrät nichts, solange der Beweis nicht stimmt.
            if (initiator) {
                f.sendRaw(myProof)
                val p = runCatching { f.recvRaw(64) }.getOrElse { throw AuthException() }
                if (!Crypto.eq(p, expected)) throw AuthException()
            } else {
                val p = f.recvRaw(64)
                if (!Crypto.eq(p, expected)) throw AuthException()
                f.sendRaw(myProof)
            }
            socket.soTimeout = 60_000
            return SecureChannel(f, if (initiator) kI else kR, if (initiator) kR else kI)
        }
    }
}
