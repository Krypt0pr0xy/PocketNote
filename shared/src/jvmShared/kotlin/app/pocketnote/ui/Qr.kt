package app.pocketnote.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR-Code (schwarz auf weiss, mit Rand), gezeichnet ohne Bilddatei. */
@Composable
fun QrCode(content: String, size: Dp = 220.dp, modifier: Modifier = Modifier) {
    val m = remember(content) {
        QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    }
    Canvas(modifier.size(size)) {
        drawRect(Color.White)
        val cell = this.size.minDimension / m.width
        for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y)) {
            drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

/** Inhalt des Kopplungs-QR-Codes: Code, Port, Adressen und Gerätename. */
object PairQr {
    private const val PREFIX = "pocketnote:pair:"

    fun encode(code: String, port: Int, hosts: List<String>, name: String) =
        PREFIX + listOf(code, port.toString(), hosts.joinToString(","), name.replace('|', ' ')).joinToString("|")

    data class Info(val code: String, val port: Int, val hosts: List<String>, val name: String)

    fun decode(s: String): Info? {
        if (!s.startsWith(PREFIX)) return null
        val p = s.removePrefix(PREFIX).split('|')
        if (p.size < 3) return null
        return Info(p[0].filter { it.isDigit() }, p[1].toIntOrNull() ?: return null, p[2].split(',').filter { it.isNotBlank() }, p.getOrElse(3) { "" })
    }
}
