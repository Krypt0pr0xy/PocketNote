package app.pocketnote.platform

/** Dateisystem-Grundfunktionen der Plattform (JVM: java.io, iPhone: okio). */
internal expect object Fs {
    fun isFile(p: String): Boolean
    fun isDirectory(p: String): Boolean
    fun exists(p: String): Boolean
    fun length(p: String): Long
    fun lastModified(p: String): Long
    fun mkdirs(p: String): Boolean
    fun delete(p: String): Boolean
    fun deleteRecursively(p: String): Boolean
    fun rename(from: String, to: String): Boolean
    /** Namen der Einträge, null wenn kein Ordner. */
    fun list(p: String): List<String>?
    fun read(p: String): ByteArray
    fun write(p: String, b: ByteArray)
    fun readHead(p: String, max: Int): ByteArray
}

/**
 * Plattformneutrale Datei (Android, PC, iPhone) mit der Schnittstelle von java.io.File,
 * die der Speicher nutzt.
 */
class File(path: String) {
    val path: String = if (path.length > 1 && !Regex("^[A-Za-z]:[\\\\/]$").matches(path)) path.trimEnd('/', '\\').ifEmpty { path } else path
    constructor(parent: File?, child: String) : this(if (parent == null) child else join(parent.path, child))
    constructor(parent: String, child: String) : this(join(parent, child))

    val name: String get() = path.substring(maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1)
    val parent: String? get() {
        val i = maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\'))
        return when { i < 0 -> null; i == 0 -> path.substring(0, 1); else -> path.substring(0, i) }
    }
    /** Übergeordneter Ordner (beim Wurzelordner er selbst). */
    val parentFile: File get() = File(parent ?: path)
    val absolutePath: String get() = path

    val isFile: Boolean get() = Fs.isFile(path)
    val isDirectory: Boolean get() = Fs.isDirectory(path)
    fun exists(): Boolean = Fs.exists(path)
    fun length(): Long = Fs.length(path)
    fun lastModified(): Long = Fs.lastModified(path)

    fun mkdirs(): Boolean = Fs.mkdirs(path)
    fun delete(): Boolean = Fs.delete(path)
    fun deleteRecursively(): Boolean = Fs.deleteRecursively(path)

    /** Umbenennen/Verschieben (wie java.io.File.renameTo). */
    fun renameTo(dest: File): Boolean = Fs.rename(path, dest.path)

    fun listFiles(): Array<File>? = Fs.list(path)?.map { File(this, it) }?.toTypedArray()
    fun listFiles(filter: (File) -> Boolean): Array<File>? = listFiles()?.filter(filter)?.toTypedArray()

    fun readBytes(): ByteArray = Fs.read(path)
    fun readText(): String = readBytes().decodeToString()
    fun writeBytes(b: ByteArray) = Fs.write(path, b)
    fun writeText(s: String) = writeBytes(s.encodeToByteArray())

    /** Höchstens [max] Byte vom Anfang lesen. */
    fun readHead(max: Int): ByteArray = Fs.readHead(path, max)

    override fun equals(other: Any?) = other is File && other.path == path
    override fun hashCode() = path.hashCode()
    override fun toString() = path

    companion object {
        val separator: String get() = if (pathSeparatorIsBackslash) "\\" else "/"
        private fun join(a: String, b: String) = if (a.isEmpty()) b else if (a.endsWith("/") || a.endsWith("\\")) a + b else a + separator + b
    }
}

/** Windows-Pfade benutzen "\\". */
expect val pathSeparatorIsBackslash: Boolean

/** Datei nur für den eigenen Benutzer lesbar machen (Tresorschlüssel). */
expect fun restrictToOwner(f: File)

/** Gerätename (Rechnername / Handymodell). */
expect fun platformDeviceName(): String

/** Aktuelle Zeit in Millisekunden. */
expect fun nowMs(): Long

/** Thread-Pool für blockierende Ein-/Ausgabe (Dateien, Sockets). */
expect val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher
