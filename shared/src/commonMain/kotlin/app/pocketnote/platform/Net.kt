package app.pocketnote.platform

import okio.IOException

/** Netzwerk ohne Java (Android/PC: java.net, iPhone: POSIX-Sockets). Alle Aufrufe blockieren. */
open class NetException(msg: String) : IOException(msg)
class NetTimeoutException : NetException("Zeitüberschreitung")
class ConnectFailedException(msg: String) : NetException(msg)

expect class TcpSocket : AutoCloseable {
    /** Lese-Zeitlimit in ms (0 = keins). */
    var soTimeout: Int
    val remoteHost: String
    val remotePort: Int
    fun readFully(b: ByteArray)
    fun write(b: ByteArray)
    override fun close()
}

expect fun tcpConnect(host: String, port: Int, timeoutMs: Int): TcpSocket

expect class TcpServer : AutoCloseable {
    val localPort: Int
    val isClosed: Boolean
    fun accept(): TcpSocket
    override fun close()
}

/** Auf [port] lauschen, sonst auf einem freien Port. */
expect fun tcpListen(port: Int): TcpServer?

class UdpPacket(val length: Int, val host: String)

expect class UdpSocket : AutoCloseable {
    val isClosed: Boolean
    /** Wartet höchstens [timeoutMs]; null bei Zeitablauf. Wirft, wenn geschlossen. */
    fun receive(buf: ByteArray, timeoutMs: Int): UdpPacket?
    fun send(data: ByteArray, host: String, port: Int)
    override fun close()
}

expect fun udpBind(port: Int): UdpSocket

expect object Net {
    /** Broadcast-Adressen aller aktiven IPv4-Netze plus 255.255.255.255. */
    fun broadcastTargets(): List<String>
    /** Eigene IPv4-Adressen. */
    fun localAddresses(): List<String>
    /** Hostname/IP auflösen (numerische Adressen). */
    fun resolve(host: String): List<String>
}

/** IP-Adresse (Text) in Bytes, null wenn keine numerische Adresse. */
fun parseIp(s0: String): ByteArray? {
    val s = s0.substringBefore('%').removePrefix("[").removeSuffix("]")
    if (s.contains('.') && !s.contains(':')) {
        val p = s.split('.'); if (p.size != 4) return null
        return ByteArray(4) { val v = p[it].toIntOrNull() ?: return null; if (v !in 0..255) return null; v.toByte() }
    }
    if (!s.contains(':')) return null
    var tail = s; var v4: ByteArray? = null
    val lastColon = s.lastIndexOf(':')
    if (s.substring(lastColon + 1).contains('.')) { v4 = parseIp(s.substring(lastColon + 1)) ?: return null; tail = s.substring(0, lastColon + 1) + "0:0" }
    val dbl = tail.indexOf("::")
    fun groups(x: String) = if (x.isEmpty()) emptyList() else x.split(':')
    val head = if (dbl >= 0) groups(tail.substring(0, dbl)) else groups(tail)
    val rest = if (dbl >= 0) groups(tail.substring(dbl + 2)) else emptyList()
    val total = head.size + rest.size
    if (total > 8 || (dbl < 0 && total != 8)) return null
    val all = head + List(8 - total) { "0" } + rest
    val out = ByteArray(16)
    for ((i, g) in all.withIndex()) { val v = g.toIntOrNull(16) ?: return null; if (v !in 0..0xffff) return null; out[2 * i] = (v ushr 8).toByte(); out[2 * i + 1] = v.toByte() }
    if (v4 != null) v4.copyInto(out, 12)
    return out
}

/** Nur Adressen aus lokalen/privaten Netzen (LAN, WLAN, Hotspot, VPN wie Tailscale). */
fun isLocalIp(host: String): Boolean {
    val b = parseIp(host) ?: return false
    fun u(i: Int) = b[i].toInt() and 0xff
    if (b.size == 4) {
        return u(0) == 127 || u(0) == 10 || (u(0) == 172 && u(1) in 16..31) || (u(0) == 192 && u(1) == 168) ||
            (u(0) == 169 && u(1) == 254) || (u(0) == 100 && (u(1) and 0xc0) == 64)
    }
    if (b.all { it == 0.toByte() }) return false
    if (b.copyOf(15).all { it == 0.toByte() } && u(15) == 1) return true                       // ::1
    if ((u(0) and 0xfe) == 0xfc) return true                                                    // fc00::/7
    if (u(0) == 0xfe && (u(1) and 0xc0) == 0x80) return true                                    // fe80::/10
    if (u(0) == 0xfe && (u(1) and 0xc0) == 0xc0) return true                                    // fec0::/10 (alt, site-local)
    if (b.copyOf(10).all { it == 0.toByte() } && u(10) == 0xff && u(11) == 0xff)                // ::ffff:a.b.c.d
        return isLocalIp("${u(12)}.${u(13)}.${u(14)}.${u(15)}")
    return false
}
