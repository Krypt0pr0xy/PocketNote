@file:OptIn(ExperimentalForeignApi::class)

package app.pocketnote.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.use
import platform.UIKit.UIDevice
import platform.posix.chmod

actual val pathSeparatorIsBackslash: Boolean = false

actual fun restrictToOwner(f: File) { chmod(f.path, 0x180u) }   // 0600

actual fun platformDeviceName(): String = UIDevice.currentDevice.name.takeIf { it.isNotBlank() } ?: "iPhone"

actual fun nowMs(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

actual val ioDispatcher: CoroutineDispatcher = Dispatchers.IO

/** iPhone: Dateien über okio (POSIX). */
internal actual object Fs {
    private val fs = FileSystem.SYSTEM
    private fun meta(p: String) = runCatching { fs.metadataOrNull(p.toPath()) }.getOrNull()
    actual fun isFile(p: String) = meta(p)?.isRegularFile == true
    actual fun isDirectory(p: String) = meta(p)?.isDirectory == true
    actual fun exists(p: String) = meta(p) != null
    actual fun length(p: String) = meta(p)?.size ?: 0L
    actual fun lastModified(p: String) = meta(p)?.lastModifiedAtMillis ?: 0L
    actual fun mkdirs(p: String) = !isDirectory(p) && runCatching { fs.createDirectories(p.toPath()); true }.getOrDefault(false)
    actual fun delete(p: String) = exists(p) && runCatching { fs.delete(p.toPath(), mustExist = false); true }.getOrDefault(false)
    actual fun deleteRecursively(p: String) = runCatching { fs.deleteRecursively(p.toPath(), mustExist = false); true }.getOrDefault(false)
    actual fun rename(from: String, to: String) = exists(from) && runCatching { fs.atomicMove(from.toPath(), to.toPath()); true }.getOrDefault(false)
    actual fun list(p: String): List<String>? = runCatching { fs.list(p.toPath()).map { it.name } }.getOrNull()
    actual fun read(p: String): ByteArray = fs.read(p.toPath()) { readByteArray() }
    actual fun write(p: String, b: ByteArray) { fs.write(p.toPath()) { write(b) } }
    actual fun readHead(p: String, max: Int): ByteArray = fs.source(p.toPath()).buffer().use { s ->
        val out = okio.Buffer(); var n = 0L
        while (n < max) { val r = s.read(out, max - n); if (r < 0) break; n += r }
        out.readByteArray()
    }
}
