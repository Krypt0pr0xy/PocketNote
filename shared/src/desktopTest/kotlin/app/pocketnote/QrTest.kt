package app.pocketnote

import app.pocketnote.ui.QrEncoder
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals

class QrTest {
    private fun decode(m: QrEncoder.Matrix): String {
        val s = 4; val q = 4; val n = (m.size + 2 * q) * s
        val img = BufferedImage(n, n, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until n) for (x in 0 until n) {
            val mx = x / s - q; val my = y / s - q
            val dark = mx in 0 until m.size && my in 0 until m.size && m[mx, my]
            img.setRGB(x, y, if (dark) 0 else 0xffffff)
        }
        val bmp = BinaryBitmap(HybridBinarizer(BufferedImageLuminanceSource(img)))
        return QRCodeReader().decode(bmp, mapOf(DecodeHintType.PURE_BARCODE to true, DecodeHintType.CHARACTER_SET to "UTF-8")).text
    }

    @Test fun roundTripManyLengths() {
        val rnd = java.util.Random(1)
        for (len in listOf(1, 5, 14, 15, 30, 60, 100, 134, 160, 220, 300, 400, 600, 900, 1200)) {
            val t = (0 until len).map { "abcXYZ0189:|,.-äöü"[rnd.nextInt(18)] }.joinToString("")
            assertEquals(t, decode(QrEncoder.encode(t)), "Länge $len")
        }
        val pair = "pocketnote:pair:12345678|48231|192.168.1.20,10.0.0.5|Laptop von Max|" + "A".repeat(43)
        assertEquals(pair, decode(QrEncoder.encode(pair)))
    }
}
