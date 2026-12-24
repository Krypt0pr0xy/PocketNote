package app.pocketnote.platform

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

actual val pathSeparatorIsBackslash: Boolean = java.io.File.separatorChar == '\\'

actual fun restrictToOwner(f: File) {
    val j = java.io.File(f.path)
    runCatching {
        java.nio.file.Files.setPosixFilePermissions(j.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))
    }.onFailure {
        j.setReadable(false, false); j.setReadable(true, true); j.setWritable(false, false); j.setWritable(true, true)
    }
}

actual fun platformDeviceName(): String = runCatching {
    System.getProperty("pocketnote.deviceName")
        ?: InetAddress.getLocalHost().hostName.takeIf { it.isNotBlank() && it != "localhost" }
}.getOrNull() ?: "Gerät"

actual fun nowMs(): Long = System.currentTimeMillis()

fun java.io.File.pn(): File = File(path)
fun File.jvm(): java.io.File = java.io.File(path)

private inline fun <T> net(block: () -> T): T = try { block() } catch (e: SocketTimeoutException) {
    throw NetTimeoutException()
} catch (e: java.net.ConnectException) {
    throw ConnectFailedException(e.message ?: "Verbindung abgelehnt")
} catch (e: java.io.IOException) {
    if (e is NetException) throw e
    throw NetException(e.message ?: e.toString())
}

actual class TcpSocket(val socket: Socket) : AutoCloseable {
    private val ins = socket.getInputStream().buffered()
    private val outs = socket.getOutputStream()
    actual var soTimeout: Int
        get() = socket.soTimeout
        set(v) { socket.soTimeout = v }
    actual val remoteHost: String get() = socket.inetAddress?.hostAddress ?: ""
    actual val remotePort: Int get() = socket.port
    actual fun readFully(b: ByteArray) = net {
        var o = 0
        while (o < b.size) { val n = ins.read(b, o, b.size - o); if (n < 0) throw NetException("Verbindung beendet"); o += n }
    }
    actual fun write(b: ByteArray) = net { outs.write(b); outs.flush() }
    actual override fun close() { runCatching { socket.close() } }
}

actual fun tcpConnect(host: String, port: Int, timeoutMs: Int): TcpSocket = net {
    val s = Socket()
    try { s.connect(InetSocketAddress(host, port), timeoutMs); s.tcpNoDelay = true } catch (e: Exception) { s.close(); throw e }
    TcpSocket(s)
}

actual class TcpServer(private val ss: ServerSocket) : AutoCloseable {
    actual val localPort: Int get() = ss.localPort
    actual val isClosed: Boolean get() = ss.isClosed
    actual fun accept(): TcpSocket = net { TcpSocket(ss.accept().also { it.tcpNoDelay = true }) }
    actual override fun close() { runCatching { ss.close() } }
}

actual fun tcpListen(port: Int): TcpServer? =
    (runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) } }.getOrNull()
        ?: runCatching { ServerSocket(0) }.getOrNull())?.let { TcpServer(it) }

actual class UdpSocket(private val ds: DatagramSocket) : AutoCloseable {
    actual val isClosed: Boolean get() = ds.isClosed
    actual fun receive(buf: ByteArray, timeoutMs: Int): UdpPacket? {
        ds.soTimeout = timeoutMs
        val p = DatagramPacket(buf, buf.size)
        return try { ds.receive(p); UdpPacket(p.length, p.address.hostAddress) } catch (_: SocketTimeoutException) { null }
            catch (e: java.io.IOException) { throw NetException(e.message ?: "UDP") }
    }
    actual fun send(data: ByteArray, host: String, port: Int) = net { ds.send(DatagramPacket(data, data.size, InetAddress.getByName(host), port)) }
    actual override fun close() { runCatching { ds.close() } }
}

actual fun udpBind(port: Int): UdpSocket = net {
    val ds = DatagramSocket(null); ds.reuseAddress = true; ds.broadcast = true
    if (port >= 0) ds.bind(InetSocketAddress(port)) else ds.bind(InetSocketAddress(0))
    UdpSocket(ds)
}

actual object Net {
    actual fun broadcastTargets(): List<String> {
        val out = linkedSetOf<String>()
        runCatching {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) if (ia.address is Inet4Address) ia.broadcast?.let { out += it.hostAddress }
            }
        }
        out += "255.255.255.255"
        return out.toList()
    }
    actual fun localAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map { it.hostAddress } }
    }.getOrDefault(emptyList())
    actual fun resolve(host: String): List<String> =
        runCatching { InetAddress.getAllByName(host).map { it.hostAddress } }.getOrDefault(emptyList())
}

actual val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO

internal actual object Fs {
    private fun f(p: String) = java.io.File(p)
    actual fun isFile(p: String) = f(p).isFile
    actual fun isDirectory(p: String) = f(p).isDirectory
    actual fun exists(p: String) = f(p).exists()
    actual fun length(p: String) = f(p).length()
    actual fun lastModified(p: String) = f(p).lastModified()
    actual fun mkdirs(p: String) = f(p).mkdirs()
    actual fun delete(p: String) = f(p).delete()
    actual fun deleteRecursively(p: String) = f(p).deleteRecursively()
    actual fun rename(from: String, to: String) = f(from).renameTo(f(to))
    actual fun list(p: String): List<String>? = f(p).list()?.toList()
    actual fun read(p: String): ByteArray = f(p).readBytes()
    actual fun write(p: String, b: ByteArray) = f(p).writeBytes(b)
    actual fun readHead(p: String, max: Int): ByteArray = java.io.FileInputStream(f(p)).use { s ->
        val b = ByteArray(max); var n = 0
        while (n < max) { val r = s.read(b, n, max - n); if (r < 0) break; n += r }
        b.copyOf(n)
    }
}
