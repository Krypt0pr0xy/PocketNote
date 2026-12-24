package app.pocketnote

import androidx.compose.runtime.Composable

/** System-Zurück (Android-Taste / Geste; PC: Esc wird im Fenster behandelt). */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/** Installierte App-Version, z. B. "0.1.0" (leer, wenn unbekannt). */
@Composable
expect fun appVersion(): String

/**
 * Selbst-Update aus dem GitHub-Branch "apk" (version.json). [auto]: stille Prüfung beim Start,
 * Dialog nur bei neuer Version; sonst ein Button für die Einstellungen.
 */
@Composable
expect fun UpdateCheck(auto: Boolean)

/** Eine zu importierende Datei: [path] = Ordner-Teile + Dateiname (ohne gemeinsamen Basisordner). */
class ImportFile(val path: List<String>, val content: String)

/** Dateien öffnen/speichern über den System-Dialog. */
interface FileActions {
    /** Markdown-/Textdateien wählen ([folder]: einen ganzen Ordner). */
    fun pickImport(folder: Boolean, onResult: (List<ImportFile>) -> Unit)
    /** Speichern unter …; [onDone] bekommt den Ort oder null (abgebrochen). */
    fun save(name: String, mime: String, data: ByteArray, onDone: (String?) -> Unit)
    /** Bilder wählen (Galerie / Datei). */
    fun pickImages(onResult: (List<ByteArray>) -> Unit)
    /** Ordner im Dateimanager öffnen (nur PC). */
    val canOpenFolder: Boolean
    fun openFolder(dir: app.pocketnote.platform.File) {}
}

@Composable
expect fun rememberFileActions(): FileActions

/** QR-Code mit der Kamera scannen (Android); null, wenn das Gerät das nicht kann. */
@Composable
expect fun rememberQrScanner(): ((onResult: (String) -> Unit) -> Unit)?

/** Bild für den PDF-Export (JPEG, ohne Transparenz). */
class PdfImage(val jpeg: ByteArray, val width: Int, val height: Int)

/** Bild zum Anzeigen dekodieren (längste Seite höchstens [maxDim]). */
expect fun decodeImage(bytes: ByteArray, maxDim: Int = 2048): androidx.compose.ui.graphics.ImageBitmap?

/** Bild zum Speichern vorbereiten: grosse Fotos verkleinern (max. 2048 px), Format PNG/JPEG/GIF/WEBP. null = kein Bild. */
expect fun prepareImage(bytes: ByteArray): ByteArray?

expect fun jpegForPdf(bytes: ByteArray): PdfImage?

/** Bild in der Zwischenablage (nur PC), sonst null. */
expect fun clipboardImage(): ByteArray?
