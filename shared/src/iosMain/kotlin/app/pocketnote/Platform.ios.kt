@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.pocketnote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.pocketnote.data.Store
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Surface
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureMetadataOutput
import platform.AVFoundation.AVCaptureMetadataOutputObjectsDelegateProtocol
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVMetadataMachineReadableCodeObject
import platform.AVFoundation.AVMetadataObjectTypeQRCode
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSItemProvider
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.writeToURL
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.UniformTypeIdentifiers.UTTypePlainText
import platform.UniformTypeIdentifiers.UTTypeText
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy

// ---------- Allgemein ----------

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) { /* iPhone: Wischgeste der Navigation, keine Zurück-Taste */ }

@Composable
actual fun appVersion(): String = remember {
    NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: ""
}

/** iPhone: Updates kommen über App Store / TestFlight. */
@Composable
actual fun UpdateCheck(auto: Boolean) {}

internal fun NSData.toBytes(): ByteArray {
    val n = length.toInt()
    if (n == 0) return ByteArray(0)
    return ByteArray(n).also { b -> b.usePinned { memcpy(it.addressOf(0), bytes, length) } }
}

internal fun ByteArray.nsData(): NSData = if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

private fun topController(): UIViewController? {
    var c = UIApplication.sharedApplication.keyWindow?.rootViewController
    while (c?.presentedViewController != null) c = c.presentedViewController
    return c
}

private fun main(f: () -> Unit) = dispatch_async(dispatch_get_main_queue()) { f() }

/** Delegates werden von UIKit nur schwach gehalten: hier festhalten, bis sie fertig sind. */
private val keep = mutableSetOf<Any>()

// ---------- Dateien ----------

private class DocPickerDelegate(val folder: Boolean, val onResult: (List<ImportFile>) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        keep -= this
        val out = mutableListOf<ImportFile>()
        for (u in didPickDocumentsAtURLs.filterIsInstance<NSURL>()) {
            val access = u.startAccessingSecurityScopedResource()
            try {
                if (folder) collect(u, emptyList(), out) else readText(u)?.let { out += ImportFile(listOf(u.lastPathComponent ?: "Notiz.md"), it) }
            } finally { if (access) u.stopAccessingSecurityScopedResource() }
        }
        onResult(out)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) { keep -= this }

    private fun readText(u: NSURL): String? = u.path?.let { NSFileManager.defaultManager.contentsAtPath(it) }?.toBytes()?.decodeToString()

    private fun collect(dir: NSURL, prefix: List<String>, out: MutableList<ImportFile>) {
        val fm = NSFileManager.defaultManager
        val names = fm.contentsOfDirectoryAtPath(dir.path ?: return, null)?.filterIsInstance<String>() ?: return
        for (n in names.sorted()) {
            if (n.startsWith(".") || out.size > 5000) continue
            val u = dir.URLByAppendingPathComponent(n) ?: continue
            val p = u.path ?: continue
            if (app.pocketnote.platform.File(p).isDirectory) collect(u, prefix + n, out)
            else if (n.endsWith(".md", true) || n.endsWith(".markdown", true) || n.endsWith(".txt", true)) readText(u)?.let { out += ImportFile(prefix + n, it) }
        }
    }
}

private class ImagePickerDelegate(val onResult: (List<ByteArray>) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, null)
        keep -= this
        val providers = didFinishPicking.filterIsInstance<PHPickerResult>().map { it.itemProvider }
        if (providers.isEmpty()) return
        val got = arrayOfNulls<ByteArray>(providers.size)
        var left = providers.size
        providers.forEachIndexed { i, p: NSItemProvider ->
            p.loadDataRepresentationForTypeIdentifier(UTTypeImage.identifier) { data, _ ->
                main {
                    got[i] = data?.toBytes()?.takeIf { it.size < 60_000_000 }
                    if (--left == 0) got.filterNotNull().takeIf { it.isNotEmpty() }?.let(onResult)
                }
            }
        }
    }
}

private class SaveDelegate(val onDone: (String?) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        keep -= this; onDone((didPickDocumentsAtURLs.firstOrNull() as? NSURL)?.lastPathComponent ?: "gespeichert")
    }
    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) { keep -= this; onDone(null) }
}

private object IosFileActions : FileActions {
    override fun pickImport(folder: Boolean, onResult: (List<ImportFile>) -> Unit) {
        val types = if (folder) listOf(UTTypeFolder) else listOf(UTTypeText, UTTypePlainText)
        val d = DocPickerDelegate(folder, onResult); keep += d
        val pk = UIDocumentPickerViewController(forOpeningContentTypes = types)
        pk.allowsMultipleSelection = !folder
        pk.delegate = d
        topController()?.presentViewController(pk, true, null)
    }

    override fun save(name: String, mime: String, data: ByteArray, onDone: (String?) -> Unit) {
        val url = NSURL.fileURLWithPath(NSTemporaryDirectory() + name)
        if (!data.nsData().writeToURL(url, true)) { onDone(null); return }
        val d = SaveDelegate(onDone); keep += d
        val pk = UIDocumentPickerViewController(forExportingURLs = listOf(url), asCopy = true)
        pk.delegate = d
        topController()?.presentViewController(pk, true, null)
    }

    override fun pickImages(onResult: (List<ByteArray>) -> Unit) {
        val cfg = PHPickerConfiguration()
        cfg.selectionLimit = 0
        cfg.filter = PHPickerFilter.imagesFilter
        val d = ImagePickerDelegate(onResult); keep += d
        val pk = PHPickerViewController(configuration = cfg)
        pk.delegate = d
        topController()?.presentViewController(pk, true, null)
    }

    override val canOpenFolder = false
}

@Composable
actual fun rememberFileActions(): FileActions = IosFileActions

// ---------- QR-Scanner (Kamera) ----------

private class QrScanner(val onResult: (String) -> Unit) : NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {
    private val session = AVCaptureSession()
    private val vc = UIViewController()
    private var done = false

    fun start() {
        val dev = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) ?: return
        val input = AVCaptureDeviceInput.deviceInputWithDevice(dev, null) as? AVCaptureDeviceInput ?: return
        if (!session.canAddInput(input)) return
        session.addInput(input)
        val out = AVCaptureMetadataOutput()
        if (!session.canAddOutput(out)) return
        session.addOutput(out)
        out.setMetadataObjectsDelegate(this, dispatch_get_main_queue())
        out.metadataObjectTypes = listOf(AVMetadataObjectTypeQRCode)
        val layer = AVCaptureVideoPreviewLayer(session = session)
        layer.videoGravity = AVLayerVideoGravityResizeAspectFill
        vc.view.backgroundColor = UIColor.blackColor
        layer.frame = vc.view.bounds
        vc.view.layer.addSublayer(layer)
        val close = UIButton.buttonWithType(UIButtonTypeSystem)
        close.setTitle("Abbrechen", UIControlStateNormal)
        close.setTitleColor(UIColor.whiteColor, UIControlStateNormal)
        close.setFrame(platform.CoreGraphics.CGRectMake(20.0, 60.0, 140.0, 44.0))
        close.addTarget(this, platform.objc.sel_registerName("cancel"), UIControlEventTouchUpInside)
        vc.view.addSubview(close)
        keep += this
        topController()?.presentViewController(vc, true, null)
        platform.darwin.dispatch_async(platform.darwin.dispatch_get_global_queue(0, 0u)) { session.startRunning() }
    }

    @ObjCAction fun cancel() { finish(null) }

    private fun finish(text: String?) {
        if (done) return
        done = true
        session.stopRunning()
        vc.dismissViewControllerAnimated(true, null)
        keep -= this
        text?.let(onResult)
    }

    override fun captureOutput(output: AVCaptureOutput, didOutputMetadataObjects: List<*>, fromConnection: AVCaptureConnection) {
        val s = didOutputMetadataObjects.filterIsInstance<AVMetadataMachineReadableCodeObject>().firstNotNullOfOrNull { it.stringValue } ?: return
        finish(s)
    }
}

@Composable
actual fun rememberQrScanner(): ((onResult: (String) -> Unit) -> Unit)? = remember {
    if (AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) == null) null
    else { cb: (String) -> Unit -> QrScanner(cb).start() }
}

// ---------- Bilder (Skia, wie am PC) ----------

private const val MAX_DIM = 2048

private fun scaled(img: Image, max: Int, white: Boolean): Image {
    val m = maxOf(img.width, img.height)
    val s = if (m > max) max.toFloat() / m else 1f
    if (s == 1f && !white) return img
    val w = (img.width * s).toInt().coerceAtLeast(1); val h = (img.height * s).toInt().coerceAtLeast(1)
    val surf = Surface.makeRasterN32Premul(w, h)
    if (white) surf.canvas.clear(Color.WHITE)
    surf.canvas.drawImageRect(img, Rect.makeWH(img.width.toFloat(), img.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()),
        SamplingMode.CATMULL_ROM, Paint(), true)
    return surf.makeImageSnapshot()
}

actual fun decodeImage(bytes: ByteArray, maxDim: Int): ImageBitmap? = runCatching {
    scaled(Image.makeFromEncoded(bytes), maxDim, false).toComposeImageBitmap()
}.getOrNull()

actual fun prepareImage(bytes: ByteArray): ByteArray? = runCatching {
    val ext = Store.imageExt(bytes)
    val img = runCatching { Image.makeFromEncoded(bytes) }.getOrNull() ?: return@runCatching if (ext != null) bytes else null
    val big = maxOf(img.width, img.height) > MAX_DIM
    if (ext != null && !big && bytes.size < 1_500_000) return@runCatching bytes
    if (ext == "gif" && !big) return@runCatching bytes
    if (ext == "png") scaled(img, MAX_DIM, false).encodeToData(EncodedImageFormat.PNG)?.bytes
    else scaled(img, MAX_DIM, true).encodeToData(EncodedImageFormat.JPEG, 85)?.bytes
}.getOrNull()

actual fun jpegForPdf(bytes: ByteArray): PdfImage? = runCatching {
    val s = scaled(Image.makeFromEncoded(bytes), 1600, true)
    val jpg = s.encodeToData(EncodedImageFormat.JPEG, 88)?.bytes ?: return@runCatching null
    PdfImage(jpg, s.width, s.height)
}.getOrNull()

/** Bild aus der Zwischenablage (Hardware-Tastatur: Cmd+V), nur wenn kein Text darin ist. */
actual fun clipboardImage(): ByteArray? = runCatching {
    val pb = UIPasteboard.generalPasteboard
    if (pb.hasStrings) return@runCatching null
    pb.image?.let { UIImagePNGRepresentation(it)?.toBytes() }
}.getOrNull()
