package app.pocketnote.sync

import app.pocketnote.crypto.Crypto
import app.pocketnote.platform.ByteReader
import app.pocketnote.platform.ByteWriter
import app.pocketnote.platform.Net
import app.pocketnote.platform.isLocalIp
import app.pocketnote.platform.nowMs
import app.pocketnote.platform.uuidBytes
import app.pocketnote.platform.uuidOf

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
    private val MAGIC = "PN2A".encodeToByteArray()
    private const val T_MEMBER: Byte = 1
    private const val T_PAIR: Byte = 2

    fun discoveryKey(vaultKey: ByteArray) = Crypto.hkdf(vaultKey, ByteArray(0), "pocketnote discovery v2", 32)

    /** Verschlüsselte Ankündigung für Geräte desselben Tresors. */
    fun encodeMember(deviceId: String, port: Int, discKey: ByteArray, state: ByteArray, ts: Long = nowMs()): ByteArray {
        val plain = ByteWriter(16 + 8 + 2 + 8).bytes(uuidBytes(deviceId))
            .long(ts).short(port).bytes(stateTag(discKey, state)).toByteArray()
        val head = MAGIC + byteArrayOf(T_MEMBER)
        val nonce = Crypto.random(12)
        return head + nonce + Crypto.seal(discKey, nonce, plain, head)
    }

    /** Offene Ankündigung im Kopplungsmodus: zufällige Kopplungs-ID, Port, Name. */
    fun encodePairing(offerId: String, port: Int, name: String): ByteArray {
        val nameB = name.encodeToByteArray().take(60).toByteArray()
        return ByteWriter(5 + 16 + 2 + 1 + nameB.size).bytes(MAGIC).byte(T_PAIR.toInt())
            .bytes(uuidBytes(offerId)).short(port).byte(nameB.size).bytes(nameB).toByteArray()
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
                val bb = ByteReader(plain)
                val id = uuidOf(bb.bytes(16))
                val ts = bb.long()
                val port = bb.short() and 0xffff
                val st = bb.bytes(8)
                Announce(id, port, member = true, pairing = false, ts = ts, state = st, name = "")
            }
            T_PAIR -> {
                if (len < 5 + 16 + 2 + 1) return null
                val bb = ByteReader(b, 5, len)
                val id = uuidOf(bb.bytes(16))
                val port = bb.short() and 0xffff
                val nl = bb.ubyte()
                if (nl > 60 || len - (5 + 16 + 2 + 1) != nl) return null
                val name = bb.bytes(nl)
                Announce(id, port, member = false, pairing = true, ts = 0, state = ByteArray(8), name = name.decodeToString().filter { !it.isISOControl() })
            }
            else -> null
        }
    }.getOrNull()

    fun stateTag(discKey: ByteArray, state: ByteArray) = Crypto.hmac(discKey, "state".encodeToByteArray(), state).copyOf(8)

    /** Nur Adressen aus lokalen/privaten Netzen (LAN, WLAN, Hotspot, VPN wie Tailscale) zulassen. */
    fun isLocal(host: String): Boolean = isLocalIp(host)

    /** Broadcast-Adressen aller aktiven Netzwerke (WLAN, LAN, Hotspot) plus 255.255.255.255. */
    fun broadcastTargets(): List<String> = Net.broadcastTargets()

    /** Eigene IPv4-Adressen (Anzeige in den Sync-Einstellungen). */
    fun localAddresses(): List<String> = Net.localAddresses()
}
