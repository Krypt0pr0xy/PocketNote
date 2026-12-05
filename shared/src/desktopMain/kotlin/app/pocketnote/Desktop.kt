package app.pocketnote

import java.io.File
import java.util.jar.JarFile

/** Version und Pfade der PC-App (aus dem Manifest der JAR, siehe desktop/build.gradle.kts). */
object DesktopInfo {
    val os: String = System.getProperty("os.name").lowercase().let { if (it.contains("win")) "windows" else if (it.contains("mac")) "mac" else "linux" }
    val platform: String = when (os) { "windows" -> "Windows"; "mac" -> "macOS"; else -> "Linux" }

    /** Die laufende JAR (null beim Start aus der Entwicklungsumgebung). */
    val jar: File? = runCatching { File(DesktopInfo::class.java.protectionDomain.codeSource.location.toURI()) }.getOrNull()?.takeIf { it.isFile && it.name.endsWith(".jar") }

    private val manifest = runCatching { jar?.let { JarFile(it).use { j -> j.manifest?.mainAttributes } } }.getOrNull()
    val versionName: String = manifest?.getValue("PocketNote-Version") ?: "dev"
    val versionCode: Long = manifest?.getValue("PocketNote-Code")?.toLongOrNull() ?: 0
    val buildId: Long = manifest?.getValue("PocketNote-Build")?.toLongOrNull() ?: 0

    /** Datenordner: Windows %APPDATA%\PocketNote, Linux ~/.local/share/PocketNote. */
    val dataDir: File = (System.getProperty("pocketnote.data")?.let { File(it) } ?: when (os) {
        "windows" -> File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "PocketNote")
        "mac" -> File(System.getProperty("user.home"), "Library/Application Support/PocketNote")
        else -> File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share"), "PocketNote")
    }).apply { mkdirs() }

    /** Hier legt das Update die neue JAR ab; der Start bevorzugt sie, wenn sie neuer ist. */
    val updateJar = File(dataDir, "app/PocketNote.jar")

    /** Notizen lesbar als Markdown: Dokumente/PocketNote (änderbar mit -Dpocketnote.notes=…). */
    val notesDir: File = System.getProperty("pocketnote.notes")?.let { File(it) }
        ?: File(System.getProperty("user.home")).let { h -> File(File(h, "Documents").takeIf { it.isDirectory } ?: h, "PocketNote") }

    val exportDir: File = File(System.getProperty("user.home")).let { h -> File(h, "Documents").takeIf { it.isDirectory } ?: h }

    fun readJarVersion(f: File): Pair<Long, Long>? = runCatching {
        JarFile(f).use { j ->
            val m = j.manifest.mainAttributes
            (m.getValue("PocketNote-Code").toLong()) to (m.getValue("PocketNote-Build")?.toLongOrNull() ?: 0)
        }
    }.getOrNull()

    /** Startet die JAR [f] mit derselben Java-Laufzeit. */
    fun launch(f: File, args: Array<String> = emptyArray()) {
        val java = File(System.getProperty("java.home"), "bin/" + if (os == "windows") "javaw.exe" else "java").takeIf { it.exists() }
            ?: File(System.getProperty("java.home"), "bin/java")
        ProcessBuilder(listOf(java.absolutePath, "-jar", f.absolutePath) + args).inheritIO().start()
    }
}
