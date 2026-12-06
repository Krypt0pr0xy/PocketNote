package app.pocketnote.sync

import app.pocketnote.crypto.Crypto
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Ankündigung im lokalen Netz (UDP-Broadcast, wie die "Announces" bei Reticulum).
 *
 * Mitglieder eines Tresors verschlüsseln ihre Ankündigung (Geräte-ID, Port, Zeit, Notizenstand) mit
 * AES-256-GCM unter einem aus dem Tresorschlüssel abgeleiteten Schlüssel: für alle anderen sind es
 * Zufallsbytes ohne Geräte-ID, die sich auch nicht verfolgen lassen. Gefälschte oder wiederholte
 * Pakete werden verworfen (GCM-Tag, streng steigende Zeit pro Gerät).
 * Ein Gerät im Kopplungsmodus kündigt zusätzlich offen Namen und Port an (mit einer zufälligen
 * Kopplungs-ID statt der Geräte-ID), damit ein neues Gerät es findet.
 */
data class Announce(
    val deviceId: String,
    val port: Int,
    val member: Boolean,
    val pairing: Boolean,
    val ts: Long,
    /** Kurzer Fingerabdruck des Notizenstands: gleich = nichts zu synchronisieren. */
    val state: ByteArray,
    val name: String,
)

object Discovery {
    const val UDP_PORT = 48230
    const val TCP_PORT = 48231
    private val MAGIC = "PN2A".toByteArray()
    private const val T_MEMBER: Byte = 1
    private const val T_PAIR: Byte = 2

    fun discoveryKey(vaultKey: ByteArray) = Crypto.hkdf(vaultKey, ByteArray(0), "pocketnote discovery v2", 32)

    /** Verschlüsselte Ankündigung für Geräte desselben Tresors. */
    fun encodeMember(deviceId: String, port: Int, discKey: ByteArray, state: ByteArray, ts: Long = System.currentTimeMillis()): ByteArray {
        val u = UUID.fromString(deviceId)
        val plain = ByteBuffer.allocate(16 + 8 + 2 + 8)
            .putLong(u.mostSignificantBits).putLong(u.leastSignificantBits)
            .putLong(ts).putShort(port.toShort()).put(stateTag(discKey, state)).array()
        val head = MAGIC + byteArrayOf(T_MEMBER)
        val nonce = Crypto.random(12)
        return head + nonce + Crypto.seal(discKey, nonce, plain, head)
    }

    /** Offene Ankündigung im Kopplungsmodus: zufällige Kopplungs-ID, Port, Name. */
    fun encodePairing(offerId: String, port: Int, name: String): ByteArray {
        val u = UUID.fromString(offerId)
        val nameB = name.toByteArray().take(60).toByteArray()
        return ByteBuffer.allocate(5 + 16 + 2 + 1 + nameB.size).put(MAGIC).put(T_PAIR)
            .putLong(u.mostSignificantBits).putLong(u.leastSignificantBits)
            .putShort(port.toShort()).put(nameB.size.toByte()).put(nameB).array()
    }

    /** Entschlüsselt eine Ankündigung; null wenn kaputt, gefälscht oder (Mitglied) nicht unser Tresor. */
    fun decode(b: ByteArray, len: Int, discKey: ByteArray?): Announce? = runCatching {
        if (len < 5 || len > 512) return null
        if (!b.copyOf(4).contentEquals(MAGIC)) return null
        when (b[4]) {
            T_MEMBER -> {
                if (discKey == null || len != 5 + 12 + 34 + 16) return null
                val head = b.copyOf(5)
                val plain = Crypto.open(discKey, b.copyOfRange(5, 17), b.copyOfRange(17, len), head)
                val bb = ByteBuffer.wrap(plain)
                val id = UUID(bb.long, bb.long).toString()
                val ts = bb.long
                val port = bb.short.toInt() and 0xffff
                val st = ByteArray(8).also { bb.get(it) }
                Announce(id, port, member = true, pairing = false, ts = ts, state = st, name = "")
            }
            T_PAIR -> {
                val bb = ByteBuffer.wrap(b, 5, len - 5)
                val id = UUID(bb.long, bb.long).toString()
                val port = bb.short.toInt() and 0xffff
                val nl = bb.get().toInt() and 0xff
                if (nl > 60 || bb.remaining() != nl) return null
                val name = ByteArray(nl).also { bb.get(it) }
                Announce(id, port, member = false, pairing = true, ts = 0, state = ByteArray(8), name = String(name).filter { !it.isISOControl() })
            }
            else -> null
        }
    }.getOrNull()

    fun stateTag(discKey: ByteArray, state: ByteArray) = Crypto.hmac(discKey, "state".toByteArray(), state).copyOf(8)

    /** Nur Adressen aus lokalen/privaten Netzen (LAN, WLAN, Hotspot, VPN wie Tailscale) zulassen. */
    fun isLocal(a: InetAddress): Boolean {
        if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress) return true
        val b = a.address
        return when (a) {
            is Inet4Address -> (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64   // 100.64.0.0/10 (CGNAT, Tailscale)
            is Inet6Address -> (b[0].toInt() and 0xfe) == 0xfc ||                                  // fc00::/7 (ULA)
                (b.copyOf(10).all { it == 0.toByte() } && b[10] == 0xff.toByte() && b[11] == 0xff.toByte() && isLocal(InetAddress.getByAddress(b.copyOfRange(12, 16))))
            else -> false
        }
    }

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
