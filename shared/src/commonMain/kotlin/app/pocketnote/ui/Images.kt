package app.pocketnote.ui

import app.pocketnote.platform.ioDispatcher
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.Icons
import app.pocketnote.Markdown
import app.pocketnote.decodeImage
import app.pocketnote.ui.icons.Image as ImageIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.pocketnote.platform.File

/** Zugriff auf Bilder der Notizen; [revision] ändert sich, wenn neue Bilder ankommen. */
class Attachments(val resolve: (String) -> File?, val revision: Int)

val LocalAttachments = compositionLocalOf { Attachments({ null }, 0) }

/** Einfacher Speicher für dekodierte Bilder (Name -> Bild), damit Scrollen nicht ständig neu dekodiert. */
private object BitmapCache {
    private val map = LinkedHashMap<String, ImageBitmap>()
    private val lock = kotlinx.atomicfu.locks.SynchronizedObject()
    fun get(k: String): ImageBitmap? = kotlinx.atomicfu.locks.synchronized(lock) { map.remove(k)?.also { map[k] = it } }
    fun put(k: String, v: ImageBitmap) = kotlinx.atomicfu.locks.synchronized(lock) {
        map.remove(k); map[k] = v
        while (map.size > 40) map.remove(map.keys.first())
    }
}

@Composable
private fun rememberImage(ref: String, maxDim: Int): ImageBitmap? {
    val att = LocalAttachments.current
    val bmp by produceState(BitmapCache.get("$ref@$maxDim"), ref, maxDim, att.revision) {
        if (value == null) value = withContext(ioDispatcher) {
            val f = att.resolve(ref)?.takeIf { it.length() < 60_000_000 } ?: return@withContext null
            decodeImage(f.readBytes(), maxDim)?.also { BitmapCache.put("$ref@$maxDim", it) }
        }
    }
    return bmp
}

/** Bild in einer Seite (Lesemodus). Klick: gross anzeigen. */
@Composable
fun AttachmentImage(img: Markdown.Image, modifier: Modifier = Modifier) {
    val bmp = rememberImage(img.ref, 1600)
    var big by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    if (bmp == null) {
        Row(
            modifier.padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(cs.surfaceVariant).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.ImageIcon, null, Modifier.size(20.dp), tint = cs.onSurfaceVariant)
            Text(" " + img.alt.ifEmpty { img.ref.substringAfterLast('/') } + " (Bild nicht vorhanden)", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        return
    }
    val density = LocalDensity.current
    val natural = with(density) { bmp.width.toDp() }
    val maxW = img.width?.dp ?: natural
    Image(
        bmp, img.alt.ifEmpty { "Bild" },
        modifier.padding(vertical = 6.dp).widthIn(max = maxW).fillMaxWidth().aspectRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1))
            .clip(RoundedCornerShape(10.dp)).clickable { big = true },
        contentScale = ContentScale.Fit,
    )
    if (big) FullImage(img.ref) { big = false }
}

@Composable
private fun FullImage(ref: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val bmp = rememberImage(ref, 3000)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)).clickable { onDismiss() }, contentAlignment = Alignment.Center) {
            if (bmp != null) Image(bmp, "Bild", Modifier.fillMaxSize().padding(16.dp), contentScale = ContentScale.Fit)
        }
    }
}

/** Vorschau der Bilder einer Seite unter dem Editor. */
@Composable
fun ImageStrip(body: String, modifier: Modifier = Modifier) {
    val imgs = remember(body) { Markdown.images(body).distinctBy { it.ref } }
    if (imgs.isEmpty()) return
    Column(modifier) {
        Text("Bilder auf dieser Seite", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in imgs) {
                val bmp = rememberImage(i.ref, 400)
                var big by remember { mutableStateOf(false) }
                Box(Modifier.size(96.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { big = true }, contentAlignment = Alignment.Center) {
                    if (bmp != null) Image(bmp, i.alt, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(Icons.Rounded.ImageIcon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (big) FullImage(i.ref) { big = false }
            }
        }
    }
}
