@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class, kotlin.uuid.ExperimentalUuidApi::class)

package app.pocketnote.platform

import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid
import kotlinx.datetime.toLocalDateTime

fun b64(b: ByteArray): String = Base64.Default.encode(b)
fun unb64(s: String): ByteArray = Base64.Default.decode(s.trim())
fun b64url(b: ByteArray): String = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(b)
fun unb64url(s: String): ByteArray = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(s.trim())

fun ByteArray.hex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
fun hex2(b: Byte): String = (b.toInt() and 0xff).toString(16).padStart(2, '0')

/** Bytes als ISO-8859-1-Text (1 Byte = 1 Zeichen). */
fun latin1(b: ByteArray, off: Int = 0, len: Int = b.size - off): String = buildString(len) { for (i in off until off + len) append((b[i].toInt() and 0xff).toChar()) }
fun String.latin1Bytes(): ByteArray = ByteArray(length) { this[it].code.toByte() }

fun newUuid(): String = Uuid.random().toString()
fun uuidBytes(s: String): ByteArray = Uuid.parse(s).toByteArray()
fun uuidOf(b: ByteArray): String = Uuid.fromByteArray(b).toString()

/** Einfacher Schreiber/Leser für Binärformate (big endian, wie java.nio.ByteBuffer). */
class ByteWriter(cap: Int = 64) {
    private var b = ByteArray(cap.coerceAtLeast(1)); private var n = 0
    val size: Int get() = n
    private fun ensure(k: Int) { if (n + k > b.size) b = b.copyOf(maxOf(b.size * 2, n + k)) }
    fun byte(v: Int) = apply { ensure(1); b[n++] = v.toByte() }
    fun short(v: Int) = apply { byte(v ushr 8); byte(v) }
    fun int(v: Int) = apply { byte(v ushr 24); byte(v ushr 16); byte(v ushr 8); byte(v) }
    fun long(v: Long) = apply { int((v ushr 32).toInt()); int(v.toInt()) }
    fun bytes(x: ByteArray) = apply { ensure(x.size); x.copyInto(b, n); n += x.size }
    fun toByteArray() = b.copyOf(n)
}

class ByteReader(private val b: ByteArray, private var pos: Int = 0, private val end: Int = b.size) {
    val remaining get() = end - pos
    val position get() = pos
    private fun need(k: Int) { if (pos + k > end) throw IllegalArgumentException("zu kurz") }
    fun byte(): Int { need(1); return b[pos++].toInt() }
    fun ubyte() = byte() and 0xff
    fun short(): Int { need(2); return ((b[pos++].toInt() and 0xff) shl 8) or (b[pos++].toInt() and 0xff) }
    fun int(): Int { var v = 0; repeat(4) { v = (v shl 8) or ubyte() }; return v }
    fun long(): Long { var v = 0L; repeat(8) { v = (v shl 8) or ubyte().toLong() }; return v }
    fun bytes(k: Int): ByteArray { need(k); return b.copyOfRange(pos, pos + k).also { pos += k } }
}

/** "dd.MM.yyyy HH:mm" in der lokalen Zeitzone. */
@OptIn(kotlin.time.ExperimentalTime::class)
fun formatDateTime(ms: Long): String {
    val d = kotlin.time.Instant.fromEpochMilliseconds(ms).toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault())
    fun p(i: Int) = i.toString().padStart(2, '0')
    return "${p(d.day)}.${p(d.month.ordinal + 1)}.${d.year} ${p(d.hour)}:${p(d.minute)}"
}

@OptIn(kotlin.time.ExperimentalTime::class)
fun isoTime(ms: Long): String = kotlin.time.Instant.fromEpochMilliseconds(ms).toString()

@OptIn(kotlin.time.ExperimentalTime::class)
fun parseIsoTime(s: String): Long = kotlin.time.Instant.parse(s.trim()).toEpochMilliseconds()

/** Zahl mit 2 Nachkommastellen, Punkt als Trenner (PDF). */
fun fmt2(v: Float): String {
    val neg = v < 0; val x = kotlin.math.round(kotlin.math.abs(v) * 100).toLong()
    return (if (neg && x != 0L) "-" else "") + (x / 100).toString() + "." + (x % 100).toString().padStart(2, '0')
}

/** %XX-Folgen (UTF-8) dekodieren; "+" bleibt. Ungültige Folgen bleiben unverändert. */
fun percentDecode(s: String): String {
    if ('%' !in s) return s
    val out = ByteWriter(s.length)
    var i = 0
    while (i < s.length) {
        if (s[i] == '%' && i + 2 < s.length) {
            val v = s.substring(i + 1, i + 3).toIntOrNull(16)
            if (v != null) { out.byte(v); i += 3; continue }
        }
        val n = if (s[i].isHighSurrogate() && i + 1 < s.length) 2 else 1
        out.bytes(s.substring(i, i + n).encodeToByteArray()); i += n
    }
    return out.toByteArray().decodeToString()
}

/** Kleine thread-sichere Map (statt ConcurrentHashMap). */
class LockedMap<K, V> {
    private val m = HashMap<K, V>()
    private val lock = kotlinx.atomicfu.locks.SynchronizedObject()
    private inline fun <T> l(f: () -> T): T = kotlinx.atomicfu.locks.synchronized(lock, f)
    operator fun get(k: K): V? = l { m[k] }
    operator fun set(k: K, v: V) { l { m[k] = v } }
    fun remove(k: K): V? = l { m.remove(k) }
    fun clear() = l { m.clear() }
    val size: Int get() = l { m.size }
    fun snapshot(): Map<K, V> = l { HashMap(m) }
    fun removeIf(p: (K, V) -> Boolean) = l { m.entries.removeAll { p(it.key, it.value) } }
    /** Wert atomar ändern; null entfernt den Eintrag. */
    fun compute(k: K, f: (V?) -> V?): V? = l { val n = f(m[k]); if (n == null) m.remove(k) else m[k] = n; n }
    /** Fügt hinzu, wenn nicht vorhanden; true = neu. */
    fun putIfAbsent(k: K, v: V): Boolean = l { if (m.containsKey(k)) false else { m[k] = v; true } }
}

private const val CP1252_80 = "€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008DŽ\u008F\u0090‘’“”•–—˜™š›œ\u009DžŸ"

/** Text als Windows-1252 (WinAnsi); nicht darstellbare Zeichen werden "?". */
fun cp1252(s: String): ByteArray {
    val out = ByteArray(s.length); var n = 0
    var i = 0
    while (i < s.length) {
        val c = s[i]
        val code = c.code
        out[n++] = when {
            code < 0x80 || code in 0xA0..0xFF -> code.toByte()
            else -> { val k = CP1252_80.indexOf(c); if (k >= 0 && code > 0xFF) (0x80 + k).toByte() else '?'.code.toByte() }
        }
        if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) i++
        i++
    }
    return out.copyOf(n)
}
