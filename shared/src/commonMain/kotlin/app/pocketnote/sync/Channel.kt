package app.pocketnote.sync

import app.pocketnote.crypto.Crypto
import app.pocketnote.platform.ByteWriter
import app.pocketnote.platform.NetException
import app.pocketnote.platform.TcpSocket
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** Nachrichten mit Längenpräfix über TCP. */
open class Framed(val socket: TcpSocket) : AutoCloseable {
    fun sendRaw(b: ByteArray) {
        if (b.size <= 64 * 1024) socket.write(ByteWriter(b.size + 4).int(b.size).bytes(b).toByteArray())
        else { socket.write(ByteWriter(4).int(b.size).toByteArray()); socket.write(b) }
    }

    fun recvRaw(max: Int = MAX_FRAME): ByteArray {
        val h = ByteArray(4); socket.readFully(h)
        val n = ((h[0].toInt() and 0xff) shl 24) or ((h[1].toInt() and 0xff) shl 16) or ((h[2].toInt() and 0xff) shl 8) or (h[3].toInt() and 0xff)
        if (n < 0 || n > max) throw NetException("frame too large")
        return ByteArray(n).also { socket.readFully(it) }
    }

    override fun close() { runCatching { socket.close() } }

    companion object { const val MAX_FRAME = 32 * 1024 * 1024 }
}

/**
 * Verschlüsselter Kanal zwischen zwei Geräten desselben Tresors (Protokoll v2, hybrid post-quanten-sicher).
 *
 * Handshake: der Initiator schickt einen frischen X25519-Schlüssel, eine Zufallszahl und einen frischen
 * ML-KEM-768-Schlüssel; der Antwortende schickt seinen X25519-Schlüssel, eine Zufallszahl und ein
 * ML-KEM-Chiffrat. Die Sitzungsschlüssel werden mit HKDF aus Tresorschlüssel ‖ X25519-Geheimnis ‖
 * ML-KEM-Geheimnis abgeleitet (Salt = Hash des gesamten Protokolls). Ein Angreifer müsste also den
 * 256-Bit-Tresorschlüssel kennen UND X25519 UND ML-KEM brechen. Danach beweist zuerst der Initiator,
 * dann der Antwortende per HMAC, dass er den Tresorschlüssel kennt; ein fremdes Gerät scheitert hier.
 * Jede Sitzung hat neue Schlüssel (Forward Secrecy, auch gegen Quantenrechner); alle Daten danach sind
 * mit AES-256-GCM (Zähler-Nonces, Replay/Reihenfolge geschützt) verschlüsselt und authentisiert.
 */
class SecureChannel private constructor(private val f: Framed, private val txKey: ByteArray, private val rxKey: ByteArray) : AutoCloseable {
    val socket: TcpSocket get() = f.socket
    private var txCtr = 0L
    private var rxCtr = 0L
    private val txLock = SynchronizedObject()

    private fun nonce(c: Long) = ByteWriter(12).int(0).long(c).toByteArray()

    fun send(plain: ByteArray) = synchronized(txLock) { f.sendRaw(Crypto.seal(txKey, nonce(txCtr++), plain)) }

    override fun close() = f.close()

    fun recv(): ByteArray = Crypto.open(rxKey, nonce(rxCtr++), f.recvRaw())

    fun sendText(s: String) = send(s.encodeToByteArray())
    fun recvText() = recv().decodeToString()

    class AuthException : NetException("Gerät gehört nicht zum selben Tresor")
    class ProtocolException(msg: String) : NetException(msg)

    companion object {
        val MAGIC = "PNOTE-SYNC-2".encodeToByteArray()
        private val OLD_MAGIC = "PNOTE-SYNC-1".encodeToByteArray()
        val INIT_LEN = MAGIC.size + 32 + 16 + Crypto.KEM_PK
        val RESP_LEN = MAGIC.size + 32 + 16 + Crypto.KEM_CT
        /** Größte erlaubte erste Nachricht (vor jeder Authentisierung). */
        const val FIRST_MAX = 4096

        fun isOldProtocol(first: ByteArray) = first.size >= OLD_MAGIC.size && first.copyOf(OLD_MAGIC.size).contentEquals(OLD_MAGIC)

        private fun hasMagic(b: ByteArray, len: Int) = b.size == len && b.copyOf(MAGIC.size).contentEquals(MAGIC)

        /** [initiator]: wir haben die Verbindung aufgebaut. [f]/[first]: bereits gelesene erste Nachricht (Antwortender). */
        fun handshake(socket: TcpSocket, vaultKey: ByteArray, initiator: Boolean, f: Framed = Framed(socket), first: ByteArray? = null): SecureChannel {
            require(vaultKey.size == 32)
            socket.soTimeout = 15_000
            val eph = Crypto.x25519()
            val myNonce = Crypto.random(16)
            val initMsg: ByteArray; val respMsg: ByteArray
            val xShared: ByteArray; val kemShared: ByteArray
            if (initiator) {
                val kem = Crypto.mlkem()
                initMsg = MAGIC + eph.pub + myNonce + kem.pub
                f.sendRaw(initMsg)
                respMsg = f.recvRaw(FIRST_MAX)
                if (!hasMagic(respMsg, RESP_LEN)) throw if (isOldProtocol(respMsg)) ProtocolException("Anderes Gerät hat eine alte Version – bitte aktualisieren") else ProtocolException("kein PocketNote-Gerät")
                var o = MAGIC.size
                xShared = eph.agree(respMsg.copyOfRange(o, o + 32)); o += 48
                kemShared = kem.decaps(respMsg.copyOfRange(o, o + Crypto.KEM_CT))
            } else {
                initMsg = first ?: f.recvRaw(FIRST_MAX)
                if (!hasMagic(initMsg, INIT_LEN)) throw if (isOldProtocol(initMsg)) ProtocolException("Anderes Gerät hat eine alte Version – bitte aktualisieren") else ProtocolException("kein PocketNote-Gerät")
                var o = MAGIC.size
                xShared = eph.agree(initMsg.copyOfRange(o, o + 32)); o += 48
                val (ct, ss) = Crypto.encaps(initMsg.copyOfRange(o, o + Crypto.KEM_PK))
                kemShared = ss
                respMsg = MAGIC + eph.pub + myNonce + ct
                f.sendRaw(respMsg)
            }
            // Kleine Ordnung / Null-Geheimnis (manipulierte X25519-Schlüssel) ablehnen
            if (xShared.all { it == 0.toByte() }) throw ProtocolException("ungültiger Schlüssel")
            val transcript = Crypto.sha256(initMsg, respMsg)
            val okm = Crypto.hkdf(vaultKey + xShared + kemShared, transcript, "pocketnote session v2", 128)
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
