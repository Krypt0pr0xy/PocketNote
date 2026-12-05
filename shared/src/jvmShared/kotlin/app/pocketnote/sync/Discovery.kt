package app.pocketnote.sync

import app.pocketnote.crypto.Crypto
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Ankündigung im lokalen Netz (UDP-Broadcast, wie die "Announces" bei Reticulum).
 * Mitglieder eines Tresors signieren sie mit einem aus dem Tresorschlüssel abgeleiteten HMAC:
 * nur Geräte derselben Person können sie prüfen, für alle anderen sind es Zufallsbytes.
 * Ein Gerät im Kopplungsmodus kündigt zusätzlich seinen Namen an, damit ein neues Gerät es findet.
 */
data class Announce(
    val deviceId: String,
    val port: Int,
    val member: Boolean,
    val pairing: Boolean,
    val ts: Long,
    /** Kurzer Fingerabdruck des Notizenstands (verschleiert): gleich = nichts zu synchronisieren. */
    val state: ByteArray,
    val tag: ByteArray,
    val name: String,
    val signed: ByteArray,
)

object Discovery {
    const val UDP_PORT = 48230
    const val TCP_PORT = 48231
    private val MAGIC = "PN1A".toByteArray()

    fun discoveryKey(vaultKey: ByteArray) = Crypto.hkdf(vaultKey, ByteArray(0), "pocketnote discovery v1", 32)

    fun encode(deviceId: String, port: Int, discKey: ByteArray?, pairing: Boolean, name: String, state: ByteArray): ByteArray {
        val u = UUID.fromString(deviceId)
        val flags = (if (discKey != null) 1 else 0) or (if (pairing) 2 else 0)
        val nameB = if (pairing) name.toByteArray().take(60).toByteArray() else ByteArray(0)
        val head = ByteBuffer.allocate(4 + 1 + 2 + 16 + 8 + 8 + 1 + nameB.size)
            .put(MAGIC).put(flags.toByte()).putShort(port.toShort())
            .putLong(u.mostSignificantBits).putLong(u.leastSignificantBits)
            .putLong(System.currentTimeMillis())
            .put(if (discKey != null) Crypto.hmac(discKey, "state".toByteArray(), state).copyOf(8) else ByteArray(8))
            .put(nameB.size.toByte()).put(nameB).array()
        val tag = if (discKey != null) Crypto.hmac(discKey, head).copyOf(16) else Crypto.random(16)
        return head + tag
    }

    fun decode(b: ByteArray, len: Int): Announce? = runCatching {
        if (len < 4 + 1 + 2 + 16 + 8 + 8 + 1 + 16) return null
        val bb = ByteBuffer.wrap(b, 0, len)
        val m = ByteArray(4).also { bb.get(it) }
        if (!m.contentEquals(MAGIC)) return null
        val flags = bb.get().toInt()
        val port = bb.short.toInt() and 0xffff
        val id = UUID(bb.long, bb.long).toString()
        val ts = bb.long
        val state = ByteArray(8).also { bb.get(it) }
        val nl = bb.get().toInt() and 0xff
        if (nl > 60) return null
        val name = ByteArray(nl).also { bb.get(it) }
        val headLen = bb.position()
        val tag = ByteArray(16).also { bb.get(it) }
        Announce(id, port, flags and 1 != 0, flags and 2 != 0, ts, state, tag, String(name), b.copyOf(headLen))
    }.getOrNull()

    /** Prüft, ob die Ankündigung von einem Gerät desselben Tresors stammt. */
    fun verify(a: Announce, discKey: ByteArray): Boolean = a.member && Crypto.eq(Crypto.hmac(discKey, a.signed).copyOf(16), a.tag)

    fun stateTag(discKey: ByteArray, state: ByteArray) = Crypto.hmac(discKey, "state".toByteArray(), state).copyOf(8)

    /** Broadcast-Adressen aller aktiven Netzwerke (WLAN, LAN, Hotspot) plus 255.255.255.255. */
    fun broadcastTargets(): List<InetAddress> {
        val out = linkedSetOf<InetAddress>()
        runCatching {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) if (ia.address is Inet4Address) ia.broadcast?.let { out += it }
            }
        }
        out += InetAddress.getByName("255.255.255.255")
        return out.toList()
    }

    /** Eigene IPv4-Adressen (Anzeige in den Sync-Einstellungen). */
    fun localAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map { it.hostAddress } }
    }.getOrDefault(emptyList())
}
