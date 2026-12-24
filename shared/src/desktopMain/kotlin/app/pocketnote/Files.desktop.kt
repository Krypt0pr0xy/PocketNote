package app.pocketnote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.awt.Desktop
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

private val textExt = Regex("(?i).*\\.(md|markdown|txt)$")

@Composable
actual fun rememberFileActions(): FileActions = remember { DesktopFiles }

@Composable
actual fun rememberQrScanner(): ((onResult: (String) -> Unit) -> Unit)? = null

object DesktopFiles : FileActions {
    private var lastDir: File? = null

    override fun pickImport(folder: Boolean, onResult: (List<ImportFile>) -> Unit) {
        val ch = JFileChooser(lastDir).apply {
            dialogTitle = if (folder) "Ordner importieren (z. B. Obsidian-Tresor)" else "Markdown-Dateien importieren"
            fileSelectionMode = if (folder) JFileChooser.DIRECTORIES_ONLY else JFileChooser.FILES_ONLY
            isMultiSelectionEnabled = !folder
            if (!folder) fileFilter = FileNameExtensionFilter("Markdown / Text (*.md, *.txt)", "md", "markdown", "txt")
        }
        if (ch.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return
        lastDir = ch.currentDirectory
        val out = mutableListOf<ImportFile>()
        if (folder) {
            val root = ch.selectedFile
            root.walkTopDown().onEnter { it == root || !it.name.startsWith(".") }.filter { it.isFile && textExt.matches(it.name) }.forEach { f ->
                val rel = f.relativeTo(root.parentFile).invariantSeparatorsPath.split('/')
                runCatching { out += ImportFile(rel, f.readText()) }
            }
        } else for (f in ch.selectedFiles) runCatching { out += ImportFile(listOf(f.name), f.readText()) }
        onResult(out)
    }

    override fun save(name: String, mime: String, data: ByteArray, onDone: (String?) -> Unit) {
        val ch = JFileChooser(lastDir ?: DesktopInfo.exportDir).apply { dialogTitle = "Speichern unter"; selectedFile = File(currentDirectory, name) }
        if (ch.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) { onDone(null); return }
        lastDir = ch.currentDirectory
        val f = ch.selectedFile
        runCatching { f.writeBytes(data) }.fold({ onDone(f.absolutePath) }, { onDone(null) })
    }

    override fun pickImages(onResult: (List<ByteArray>) -> Unit) {
        val ch = JFileChooser(lastDir).apply {
            dialogTitle = "Bilder einfügen"; isMultiSelectionEnabled = true
            fileFilter = FileNameExtensionFilter("Bilder (png, jpg, gif, webp, bmp)", "png", "jpg", "jpeg", "gif", "webp", "bmp")
        }
        if (ch.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return
        lastDir = ch.currentDirectory
        val list = ch.selectedFiles.filter { it.length() < 60_000_000 }.mapNotNull { runCatching { it.readBytes() }.getOrNull() }
        if (list.isNotEmpty()) onResult(list)
    }

    override val canOpenFolder = true
    override fun openFolder(d: app.pocketnote.platform.File) {
        val dir = File(d.path)
        Thread {
            runCatching { Desktop.getDesktop().open(dir) }.onFailure {
                runCatching { ProcessBuilder(if (DesktopInfo.os == "windows") listOf("explorer", dir.absolutePath) else listOf("xdg-open", dir.absolutePath)).start() }
            }
        }.start()
    }
}
