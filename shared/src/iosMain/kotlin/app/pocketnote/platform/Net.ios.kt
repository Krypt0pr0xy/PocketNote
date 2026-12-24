@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)

package app.pocketnote.platform

import kotlinx.atomicfu.atomic
import kotlinx.cinterop.*
import platform.posix.*
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.darwin.ifaddrs
import platform.darwin.inet_ntop
import platform.darwin.inet_pton

private fun err(what: String) = NetException("$what: " + (strerror(errno)?.toKString() ?: "Fehler $errno"))

private fun swap16(v: Int): UShort = (((v and 0xff) shl 8) or ((v shr 8) and 0xff)).toUShort()

/** Wartet, bis [fd] lesbar/schreibbar ist; false bei Zeitablauf. [timeoutMs] <= 0: unbegrenzt. */
private fun waitFd(fd: Int, events: Int, timeoutMs: Int): Boolean = memScoped {
    val p = alloc<pollfd>()
    p.fd = fd; p.events = events.toShort(); p.revents = 0
    while (true) {
        val r = poll(p.ptr, 1u, if (timeoutMs <= 0) -1 else timeoutMs)
        if (r < 0) { if (errno == EINTR) continue; throw err("poll") }
        return r > 0
    }
    @Suppress("UNREACHABLE_CODE") false
}

private fun setInt(fd: Int, level: Int, opt: Int, v: Int) = memScoped {
    val x = alloc<IntVar>(); x.value = v
    setsockopt(fd, level, opt, x.ptr, sizeOf<IntVar>().convert())
}

private fun addrString(sa: CPointer<sockaddr>?): String = memScoped {
    if (sa == null) return ""
    val buf = allocArray<ByteVar>(64)
    val r = when (sa.pointed.sa_family.toInt()) {
        AF_INET -> inet_ntop(AF_INET, sa.reinterpret<sockaddr_in>().pointed.sin_addr.ptr, buf, 64u)
        AF_INET6 -> inet_ntop(AF_INET6, sa.reinterpret<sockaddr_in6>().pointed.sin6_addr.ptr, buf, 64u)
        else -> null
    }
    if (r == null) "" else buf.toKString().removePrefix("::ffff:")
}

private fun portOf(sa: CPointer<sockaddr>?): Int {
    if (sa == null) return 0
    val p = when (sa.pointed.sa_family.toInt()) {
        AF_INET -> sa.reinterpret<sockaddr_in>().pointed.sin_port.toInt()
        AF_INET6 -> sa.reinterpret<sockaddr_in6>().pointed.sin6_port.toInt()
        else -> return 0
    }
    return swap16(p).toInt()
}

private fun ipv4(host: String): UInt? = memScoped {
    val a = alloc<in_addr>()
    if (inet_pton(AF_INET, host.removePrefix("::ffff:"), a.ptr) == 1) a.s_addr else null
}

private fun MemScope.sockaddrV4(addr: UInt, port: Int): sockaddr_in {
    val sa = alloc<sockaddr_in>()
    memset(sa.ptr, 0, sizeOf<sockaddr_in>().convert())
    sa.sin_len = sizeOf<sockaddr_in>().toUByte()
    sa.sin_family = AF_INET.convert()
    sa.sin_port = swap16(port)
    sa.sin_addr.s_addr = addr
    return sa
}

actual class TcpSocket internal constructor(private val fd: Int, actual val remoteHost: String, actual val remotePort: Int) : AutoCloseable {
    private val closed = atomic(false)
    actual var soTimeout: Int = 0

    init { setInt(fd, SOL_SOCKET, SO_NOSIGPIPE, 1); setInt(fd, IPPROTO_TCP, TCP_NODELAY, 1) }

    actual fun readFully(b: ByteArray) {
        var o = 0
        while (o < b.size) {
            if (closed.value) throw NetException("Verbindung geschlossen")
            if (soTimeout > 0 && !waitFd(fd, POLLIN, soTimeout)) throw NetTimeoutException()
            val n = b.usePinned { p -> recv(fd, p.addressOf(o), (b.size - o).convert(), 0) }.toLong()
            if (n == 0L) throw NetException("Verbindung beendet")
            if (n < 0) { if (errno == EINTR) continue; throw err("Lesen") }
            o += n.toInt()
        }
    }

    actual fun write(b: ByteArray) {
        var o = 0
        while (o < b.size) {
            if (closed.value) throw NetException("Verbindung geschlossen")
            val n = b.usePinned { p -> send(fd, p.addressOf(o), (b.size - o).convert(), 0) }.toLong()
            if (n < 0) { if (errno == EINTR) continue; throw err("Senden") }
            o += n.toInt()
        }
    }

    actual override fun close() { if (closed.compareAndSet(false, true)) { shutdown(fd, SHUT_RDWR); close(fd) } }
}

actual fun tcpConnect(host: String, port: Int, timeoutMs: Int): TcpSocket = memScoped {
    val hints = alloc<addrinfo>()
    memset(hints.ptr, 0, sizeOf<addrinfo>().convert())
    hints.ai_family = AF_UNSPEC; hints.ai_socktype = SOCK_STREAM; hints.ai_flags = AI_NUMERICSERV
    val res = alloc<CPointerVar<addrinfo>>()
    if (getaddrinfo(host, port.toString(), hints.ptr, res.ptr) != 0) throw ConnectFailedException("Adresse $host nicht gefunden")
    var timedOut = false
    try {
        var ai = res.value
        while (ai != null) {
            val a = ai.pointed
            val fd = socket(a.ai_family, a.ai_socktype, a.ai_protocol)
            if (fd >= 0) {
                val fl = fcntl(fd, F_GETFL, 0)
                fcntl(fd, F_SETFL, fl or O_NONBLOCK)
                var ok = connect(fd, a.ai_addr, a.ai_addrlen) == 0
                if (!ok && errno == EINPROGRESS) {
                    if (waitFd(fd, POLLOUT, timeoutMs)) {
                        val e = alloc<IntVar>(); val len = alloc<socklen_tVar>(); len.value = sizeOf<IntVar>().convert()
                        getsockopt(fd, SOL_SOCKET, SO_ERROR, e.ptr, len.ptr)
                        ok = e.value == 0
                        if (e.value == ETIMEDOUT) timedOut = true
                    } else timedOut = true
                }
                if (ok) { fcntl(fd, F_SETFL, fl); return TcpSocket(fd, addrString(a.ai_addr), port) }
                close(fd)
            }
            ai = a.ai_next
        }
    } finally { freeaddrinfo(res.value) }
    throw if (timedOut) NetTimeoutException() else ConnectFailedException("Verbindung abgelehnt")
}

actual class TcpServer internal constructor(private val fd: Int, actual val localPort: Int) : AutoCloseable {
    private val closed = atomic(false)
    actual val isClosed: Boolean get() = closed.value

    actual fun accept(): TcpSocket {
        while (!closed.value) {
            if (!waitFd(fd, POLLIN, 500)) continue
            val s = memScoped {
                val sa = alloc<sockaddr_storage>(); val len = alloc<socklen_tVar>(); len.value = sizeOf<sockaddr_storage>().convert()
                val c = accept(fd, sa.ptr.reinterpret(), len.ptr)
                if (c < 0) null else TcpSocket(c, addrString(sa.ptr.reinterpret()), portOf(sa.ptr.reinterpret()))
            }
            if (s != null) return s
        }
        throw NetException("geschlossen")
    }

    actual override fun close() { if (closed.compareAndSet(false, true)) close(fd) }
}

private fun listenOn(port: Int): TcpServer? = memScoped {
    val fd = socket(AF_INET, SOCK_STREAM, 0)
    if (fd < 0) return null
    setInt(fd, SOL_SOCKET, SO_REUSEADDR, 1)
    val sa = sockaddrV4(0u, port)
    if (bind(fd, sa.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) != 0 || listen(fd, 16) != 0) { close(fd); return null }
    val len = alloc<socklen_tVar>(); len.value = sizeOf<sockaddr_in>().convert()
    getsockname(fd, sa.ptr.reinterpret(), len.ptr)
    TcpServer(fd, swap16(sa.sin_port.toInt()).toInt())
}

actual fun tcpListen(port: Int): TcpServer? = listenOn(port) ?: listenOn(0)

actual class UdpSocket internal constructor(private val fd: Int) : AutoCloseable {
    private val closed = atomic(false)
    actual val isClosed: Boolean get() = closed.value

    actual fun receive(buf: ByteArray, timeoutMs: Int): UdpPacket? {
        if (closed.value) throw NetException("geschlossen")
        if (!waitFd(fd, POLLIN, timeoutMs)) return null
        return memScoped {
            val sa = alloc<sockaddr_storage>(); val len = alloc<socklen_tVar>(); len.value = sizeOf<sockaddr_storage>().convert()
            val n = buf.usePinned { p -> recvfrom(fd, p.addressOf(0), buf.size.convert(), 0, sa.ptr.reinterpret(), len.ptr) }.toLong()
            if (n < 0) { if (closed.value) throw NetException("geschlossen"); null } else UdpPacket(n.toInt(), addrString(sa.ptr.reinterpret()))
        }
    }

    actual fun send(data: ByteArray, host: String, port: Int) {
        val a = ipv4(host) ?: throw NetException("nur IPv4: $host")
        memScoped {
            val sa = sockaddrV4(a, port)
            val n = data.usePinned { p -> sendto(fd, p.addressOf(0), data.size.convert(), 0, sa.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) }
            if (n.toLong() < 0) throw err("UDP")
        }
    }

    actual override fun close() { if (closed.compareAndSet(false, true)) close(fd) }
}

actual fun udpBind(port: Int): UdpSocket = memScoped {
    val fd = socket(AF_INET, SOCK_DGRAM, 0)
    if (fd < 0) throw err("UDP")
    setInt(fd, SOL_SOCKET, SO_REUSEADDR, 1); setInt(fd, SOL_SOCKET, SO_REUSEPORT, 1); setInt(fd, SOL_SOCKET, SO_BROADCAST, 1)
    val sa = sockaddrV4(0u, port.coerceAtLeast(0))
    if (bind(fd, sa.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) != 0) { val e = err("UDP-Port $port"); close(fd); throw e }
    UdpSocket(fd)
}

actual object Net {
    private inline fun eachV4(f: (addr: CPointer<sockaddr>, flags: UInt, broadcast: CPointer<sockaddr>?) -> Unit): Unit = memScoped {
        val list = alloc<CPointerVar<ifaddrs>>()
        if (getifaddrs(list.ptr) != 0) return
        try {
            var i = list.value
            while (i != null) {
                val x = i.pointed
                val a = x.ifa_addr
                if (a != null && a.pointed.sa_family.toInt() == AF_INET) f(a, x.ifa_flags, x.ifa_dstaddr)
                i = x.ifa_next
            }
        } finally { freeifaddrs(list.value) }
    }

    actual fun broadcastTargets(): List<String> {
        val out = linkedSetOf<String>()
        eachV4 { _, flags, b ->
            if (flags.toInt() and IFF_UP != 0 && flags.toInt() and IFF_LOOPBACK == 0 && flags.toInt() and IFF_BROADCAST != 0 && b != null)
                addrString(b).takeIf { it.isNotEmpty() }?.let { out += it }
        }
        out += "255.255.255.255"
        return out.toList()
    }

    actual fun localAddresses(): List<String> {
        val out = linkedSetOf<String>()
        eachV4 { a, flags, _ -> if (flags.toInt() and IFF_UP != 0 && flags.toInt() and IFF_LOOPBACK == 0) out += addrString(a) }
        return out.filter { it.isNotEmpty() }
    }

    actual fun resolve(host: String): List<String> = memScoped {
        val hints = alloc<addrinfo>()
        memset(hints.ptr, 0, sizeOf<addrinfo>().convert())
        hints.ai_family = AF_UNSPEC; hints.ai_socktype = SOCK_STREAM
        val res = alloc<CPointerVar<addrinfo>>()
        if (getaddrinfo(host, null, hints.ptr, res.ptr) != 0) return emptyList()
        val out = linkedSetOf<String>()
        try {
            var ai = res.value
            while (ai != null) { addrString(ai.pointed.ai_addr).takeIf { it.isNotEmpty() }?.let { out += it }; ai = ai.pointed.ai_next }
        } finally { freeaddrinfo(res.value) }
        out.toList()
    }
}
