package app.pocketnote

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.documentfile.provider.DocumentFile
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val textExt = Regex("(?i).*\\.(md|markdown|txt)$")

@Composable
actual fun rememberFileActions(): FileActions {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val holder = remember { object { var onImport: ((List<ImportFile>) -> Unit)? = null; var pending: Pair<ByteArray, (String?) -> Unit>? = null; var onImages: ((List<ByteArray>) -> Unit)? = null } }

    fun name(u: Uri): String = runCatching {
        ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: u.lastPathSegment?.substringAfterLast('/') ?: "Import.md"

    fun readText(u: Uri) = ctx.contentResolver.openInputStream(u)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""

    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val cb = holder.onImport ?: return@rememberLauncherForActivityResult
        scope.launch {
            val list = withContext(Dispatchers.IO) { uris.mapNotNull { u -> runCatching { ImportFile(listOf(name(u)), readText(u)) }.getOrNull() } }
            cb(list)
        }
    }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val cb = holder.onImport ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                val out = mutableListOf<ImportFile>()
                fun walk(d: DocumentFile, path: List<String>, depth: Int) {
                    if (depth > 8) return
                    for (f in d.listFiles()) {
                        val n = f.name ?: continue
                        if (n.startsWith(".")) continue
                        if (f.isDirectory) walk(f, path + n, depth + 1)
                        else if (textExt.matches(n)) runCatching { out += ImportFile(path + n, readText(f.uri)) }
                    }
                }
                DocumentFile.fromTreeUri(ctx, uri)?.let { root -> walk(root, listOf(root.name ?: "Import"), 0) }
                out
            }
            cb(list)
        }
    }
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        val cb = holder.onImages ?: return@rememberLauncherForActivityResult
        holder.onImages = null
        scope.launch {
            val list = withContext(Dispatchers.IO) { uris.mapNotNull { u -> runCatching { ctx.contentResolver.openInputStream(u)?.use { it.readBytes() } }.getOrNull() } }
            if (list.isNotEmpty()) cb(list)
        }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val (data, done) = holder.pending ?: return@rememberLauncherForActivityResult
        holder.pending = null
        if (uri == null) { done(null); return@rememberLauncherForActivityResult }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(data) } }.isSuccess }
            done(if (ok) name(uri) else null)
        }
    }
    return remember {
        object : FileActions {
            override fun pickImport(folder: Boolean, onResult: (List<ImportFile>) -> Unit) {
                holder.onImport = { l -> onResult(l.filter { folder || textExt.matches(it.path.last()) || it.content.isNotEmpty() }) }
                if (folder) tree.launch(null) else files.launch(arrayOf("text/markdown", "text/plain", "text/x-markdown", "application/octet-stream"))
            }
            override fun save(name: String, mime: String, data: ByteArray, onDone: (String?) -> Unit) {
                holder.pending = data to onDone
                saver.launch(name)
            }
            override fun pickImages(onResult: (List<ByteArray>) -> Unit) {
                holder.onImages = onResult
                images.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            override val canOpenFolder = false
        }
    }
}

@Composable
actual fun rememberQrScanner(): ((onResult: (String) -> Unit) -> Unit)? {
    val holder = remember { object { var cb: ((String) -> Unit)? = null } }
    val launcher = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { c -> holder.cb?.invoke(c) } }
    return remember {
        { cb: (String) -> Unit ->
            holder.cb = cb
            launcher.launch(
                ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("QR-Code vom anderen Gerät scannen")
                    .setBeepEnabled(false).setOrientationLocked(false),
            )
        }
    }
}
