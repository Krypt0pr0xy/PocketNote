package app.pocketnote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.pocketnote.data.Store
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/** Dekodiert mit ImageDecoder (beachtet die Drehung von Handyfotos), längste Seite ≤ [max]. */
private fun decode(bytes: ByteArray, max: Int): Bitmap? = runCatching {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, info, _ ->
        val m = maxOf(info.size.width, info.size.height)
        if (m > max) { val s = max.toFloat() / m; d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1)) }
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
}.getOrNull() ?: runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()

actual fun decodeImage(bytes: ByteArray, maxDim: Int): ImageBitmap? = decode(bytes, maxDim)?.asImageBitmap()

private fun compress(b: Bitmap, fmt: Bitmap.CompressFormat, q: Int) = ByteArrayOutputStream().also { b.compress(fmt, q, it) }.toByteArray()

private fun onWhite(b: Bitmap): Bitmap {
    val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
    Canvas(out).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(b, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG)) }
    return out
}

actual fun prepareImage(bytes: ByteArray): ByteArray? {
    val ext = Store.imageExt(bytes)
    val bmp = decode(bytes, 2048) ?: return if (ext != null) bytes else null
    // Kleine Bilder unverändert lassen (ausser JPEG-Fotos, die evtl. noch gedreht werden müssen)
    if (ext == "png" || ext == "gif" || ext == "webp") if (bytes.size < 1_500_000 && maxOf(bmp.width, bmp.height) < 2048) return bytes
    return if (bmp.hasAlpha() && ext == "png") compress(bmp, Bitmap.CompressFormat.PNG, 100) else compress(onWhite(bmp), Bitmap.CompressFormat.JPEG, 85)
}

actual fun jpegForPdf(bytes: ByteArray): PdfImage? {
    val bmp = decode(bytes, 1600) ?: return null
    return PdfImage(compress(onWhite(bmp), Bitmap.CompressFormat.JPEG, 88), bmp.width, bmp.height)
}

actual fun clipboardImage(): ByteArray? = null
