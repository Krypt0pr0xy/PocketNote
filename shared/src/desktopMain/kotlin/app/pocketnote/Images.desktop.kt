package app.pocketnote

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.pocketnote.data.Store
import java.awt.Color
import java.awt.RenderingHints
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

actual fun decodeImage(bytes: ByteArray, maxDim: Int): ImageBitmap? = runCatching {
    val img = org.jetbrains.skia.Image.makeFromEncoded(bytes)
    val m = maxOf(img.width, img.height)
    if (m <= maxDim) return@runCatching img.toComposeImageBitmap()
    val s = maxDim.toFloat() / m
    val w = (img.width * s).toInt().coerceAtLeast(1); val h = (img.height * s).toInt().coerceAtLeast(1)
    val surf = org.jetbrains.skia.Surface.makeRasterN32Premul(w, h)
    surf.canvas.drawImageRect(img, org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()))
    surf.makeImageSnapshot().toComposeImageBitmap()
}.getOrNull()

private const val MAX_DIM = 2048

private fun scaled(src: BufferedImage, max: Int, alpha: Boolean): BufferedImage {
    val m = maxOf(src.width, src.height)
    val s = if (m > max) max.toDouble() / m else 1.0
    val w = (src.width * s).toInt().coerceAtLeast(1); val h = (src.height * s).toInt().coerceAtLeast(1)
    val out = BufferedImage(w, h, if (alpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
    val g = out.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
    if (!alpha) { g.color = Color.WHITE; g.fillRect(0, 0, w, h) }
    g.drawImage(src, 0, 0, w, h, null); g.dispose()
    return out
}

private fun jpeg(img: BufferedImage, q: Float = 0.85f): ByteArray {
    val out = ByteArrayOutputStream()
    val wr = ImageIO.getImageWritersByFormatName("jpg").next()
    ImageIO.createImageOutputStream(out).use { ios ->
        wr.output = ios
        val p = wr.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = q }
        wr.write(null, IIOImage(img, null, null), p)
    }
    wr.dispose()
    return out.toByteArray()
}

private fun png(img: BufferedImage) = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()

actual fun prepareImage(bytes: ByteArray): ByteArray? = runCatching {
    val ext = Store.imageExt(bytes)
    val img = ImageIO.read(bytes.inputStream())
    if (img == null) return@runCatching if (ext != null) bytes else null   // z. B. WEBP: unverändert
    val big = maxOf(img.width, img.height) > MAX_DIM
    if (ext != null && !big && bytes.size < 1_500_000) return@runCatching bytes
    if (ext == "gif" && !big) return@runCatching bytes
    val alpha = img.colorModel.hasAlpha()
    if (alpha && ext == "png") png(scaled(img, MAX_DIM, true)) else jpeg(scaled(img, MAX_DIM, false))
}.getOrNull()

actual fun jpegForPdf(bytes: ByteArray): PdfImage? = runCatching {
    val img = ImageIO.read(bytes.inputStream()) ?: return@runCatching null
    val s = scaled(img, 1600, false)
    PdfImage(jpeg(s, 0.88f), s.width, s.height)
}.getOrNull()

actual fun clipboardImage(): ByteArray? = runCatching {
    val cb = Toolkit.getDefaultToolkit().systemClipboard
    if (!cb.isDataFlavorAvailable(DataFlavor.imageFlavor) || cb.isDataFlavorAvailable(DataFlavor.stringFlavor)) return@runCatching null
    val img = cb.getData(DataFlavor.imageFlavor) as? java.awt.Image ?: return@runCatching null
    val bi = BufferedImage(img.getWidth(null).coerceAtLeast(1), img.getHeight(null).coerceAtLeast(1), BufferedImage.TYPE_INT_ARGB)
    bi.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
    png(bi)
}.getOrNull()
