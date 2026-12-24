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
import app.pocketnote.platform.unb64url

/** QR-Code (schwarz auf weiss, mit Rand), gezeichnet ohne Bilddatei. */
@Composable
fun QrCode(content: String, size: Dp = 220.dp, modifier: Modifier = Modifier) {
    val m = remember(content) { QrEncoder.encode(content) }
    val margin = 2
    Canvas(modifier.size(size)) {
        drawRect(Color.White)
        val cell = this.size.minDimension / (m.size + 2 * margin)
        for (y in 0 until m.size) for (x in 0 until m.size) if (m.get(x, y)) {
            drawRect(Color.Black, Offset((x + margin) * cell, (y + margin) * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

/** Inhalt des Kopplungs-QR-Codes: Code, Port, Adressen und Gerätename. */
object PairQr {
    private const val PREFIX = "pocketnote:pair:"

    /** [secret]: 256-Bit-QR-Geheimnis (Base64url), geht nie über das Netz. */
    fun encode(code: String, port: Int, hosts: List<String>, name: String, secret: String? = null) =
        PREFIX + listOfNotNull(code, port.toString(), hosts.joinToString(","), name.replace('|', ' '), secret).joinToString("|")

    data class Info(val code: String, val port: Int, val hosts: List<String>, val name: String, val secret: ByteArray? = null)

    fun decode(s: String): Info? {
        if (!s.startsWith(PREFIX)) return null
        val p = s.removePrefix(PREFIX).split('|')
        if (p.size < 3) return null
        val secret = p.getOrNull(4)?.let { runCatching { unb64url(it) }.getOrNull() }?.takeIf { it.size == 32 }
        val port = p[1].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        return Info(p[0].filter { it.isDigit() }.take(8), port, p[2].split(',').filter { it.isNotBlank() }.take(8), p.getOrElse(3) { "" }.take(60), secret)
    }
}
