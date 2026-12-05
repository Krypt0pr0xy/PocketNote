package app.pocketnote.desktop

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter

/** Fenster-Icon: Notizblatt mit Verbindungspunkten (gleiches Motiv wie das Android-Icon). */
object AppIcon : Painter() {
    override val intrinsicSize = Size(108f, 108f)
    override fun DrawScope.onDraw() {
        val s = size.minDimension / 108f
        drawRoundRect(Color(0xFF0E1116), cornerRadius = CornerRadius(24 * s))
        drawRoundRect(Color(0xFFE8EDF2), topLeft = Offset(30 * s, 24 * s), size = Size(40 * s, 56 * s), cornerRadius = CornerRadius(5 * s))
        for (i in 0..2) drawLine(Color(0xFF8A94A3), Offset(37 * s, (38 + i * 10) * s), Offset(63 * s, (38 + i * 10) * s), 3 * s, StrokeCap.Round)
        drawLine(Color(0xFF2EC4B6), Offset(66 * s, 70 * s), Offset(80 * s, 56 * s), 3.4f * s, StrokeCap.Round)
        drawCircle(Color(0xFF2EC4B6), 6 * s, Offset(66 * s, 72 * s))
        drawCircle(Color(0xFFF4A261), 6 * s, Offset(82 * s, 54 * s))
        drawCircle(Color(0xFF0E1116), 2.2f * s, Offset(82 * s, 54 * s), style = Stroke(1.5f * s))
    }
}
