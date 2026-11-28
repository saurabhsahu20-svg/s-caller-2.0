package com.scaller.premium.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

enum class Symbol { PHONE, END_CALL, KEYPAD, CONTACTS, RECENTS, SETTINGS, SEARCH, CLOSE, CHECK, SHIELD, VOLUME, MIC, HOLD, BACKSPACE, PLUS, CHEVRON, SIM, BELL, LOCK, ARROW_BACK, INCOMING, OUTGOING, MISSED, MESSAGE, STAR, STAR_FILLED, CAMERA, WHATSAPP, TELEGRAM, FLIP, HAND, SWAP, MERGE, GROUP, COPY, SHARE, INFO, MORE, DELETE }

/** Small original vector drawings, so the APK does not ship a large icon pack. */
@Composable
fun SIcon(symbol: Symbol, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface, description: String? = null) {
    Canvas(modifier.size(24.dp).then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        withTransform({ scale(size.width / 24f, size.height / 24f, Offset.Zero) }) {
            val line = Stroke(width = 1.8f, cap = StrokeCap.Round)
            fun ln(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, Offset(x1, y1), Offset(x2, y2), strokeWidth = 1.8f, cap = StrokeCap.Round)
            when (symbol) {
                Symbol.PHONE -> drawPath(Path().apply {
                    moveTo(5f, 3f); lineTo(9f, 3f); lineTo(10.7f, 7.8f); lineTo(8.2f, 9.6f)
                    cubicTo(9.5f, 12.3f, 11.7f, 14.5f, 14.4f, 15.8f); lineTo(16.2f, 13.3f); lineTo(21f, 15f)
                    lineTo(21f, 19f); quadraticBezierTo(21f, 21f, 19f, 21f); cubicTo(10.3f, 20.6f, 3.4f, 13.7f, 3f, 5f)
                    quadraticBezierTo(3f, 3f, 5f, 3f); close()
                }, color, style = line)
                Symbol.END_CALL -> drawPath(Path().apply {
                    moveTo(3f, 15f); lineTo(3f, 11f); cubicTo(8f, 6f, 16f, 6f, 21f, 11f); lineTo(21f, 15f)
                    lineTo(16.5f, 15f); lineTo(16.5f, 11.8f); quadraticBezierTo(12f, 9.8f, 7.5f, 11.8f); lineTo(7.5f, 15f); close()
                }, color, style = line)
                Symbol.KEYPAD -> for (r in 0..3) for (c in 0..2) drawCircle(color, 1.25f, Offset(6f + c * 6, 3.5f + r * 5.5f))
                Symbol.CONTACTS -> { drawCircle(color, 3.7f, Offset(12f, 7.2f), style = line); drawPath(Path().apply { moveTo(4f, 21f); lineTo(4f, 19f); cubicTo(4f, 12f, 20f, 12f, 20f, 19f); lineTo(20f, 21f) }, color, style = line) }
                Symbol.RECENTS -> { drawCircle(color, 8.5f, Offset(12f, 12f), style = line); ln(12f, 7f, 12f, 12f); ln(12f, 12f, 16f, 14f) }
                Symbol.SETTINGS -> { drawCircle(color, 7f, Offset(12f, 12f), style = line); drawCircle(color, 2.5f, Offset(12f, 12f), style = line); for (i in 0..7) { val a = i * kotlin.math.PI / 4; ln((12 + 8 * kotlin.math.cos(a)).toFloat(), (12 + 8 * kotlin.math.sin(a)).toFloat(), (12 + 10 * kotlin.math.cos(a)).toFloat(), (12 + 10 * kotlin.math.sin(a)).toFloat()) } }
                Symbol.SEARCH -> { drawCircle(color, 6.5f, Offset(10f, 10f), style = line); ln(15f, 15f, 21f, 21f) }
                Symbol.CLOSE -> { ln(6f, 6f, 18f, 18f); ln(18f, 6f, 6f, 18f) }
                Symbol.DELETE -> {
                    ln(4f, 6f, 20f, 6f)
                    drawPath(Path().apply { moveTo(9f, 6f); lineTo(9f, 3f); lineTo(15f, 3f); lineTo(15f, 6f) }, color, style = line)
                    drawPath(Path().apply { moveTo(6f, 6f); lineTo(7f, 21f); lineTo(17f, 21f); lineTo(18f, 6f) }, color, style = line)
                    ln(10f, 10f, 10.5f, 17f); ln(14f, 10f, 13.5f, 17f)
                }
                Symbol.CHECK -> { ln(4f, 12f, 9f, 17f); ln(9f, 17f, 20f, 6f) }
                Symbol.SHIELD -> { drawPath(Path().apply { moveTo(12f, 2f); lineTo(21f, 6f); lineTo(19f, 15f); quadraticBezierTo(17f, 19f, 12f, 22f); quadraticBezierTo(7f, 19f, 5f, 15f); lineTo(3f, 6f); close() }, color, style = line); ln(8f, 11f, 11f, 14f); ln(11f, 14f, 16f, 9f) }
                Symbol.VOLUME -> { drawPath(Path().apply { moveTo(3f, 9f); lineTo(7f, 9f); lineTo(12f, 5f); lineTo(12f, 19f); lineTo(7f, 15f); lineTo(3f, 15f); close() }, color, style = line); drawArc(color, -55f, 110f, false, Offset(9f, 5f), Size(12f, 14f), style = line); drawArc(color, -55f, 110f, false, Offset(12f, 8f), Size(6f, 8f), style = line) }
                Symbol.MIC -> { drawRoundRect(color, Offset(9f, 2f), Size(6f, 12f), androidx.compose.ui.geometry.CornerRadius(3f), style = line); drawArc(color, 0f, 180f, false, Offset(6f, 5f), Size(12f, 12f), style = line); ln(12f, 17f, 12f, 22f); ln(8f, 22f, 16f, 22f) }
                Symbol.HOLD -> { ln(8f, 5f, 8f, 19f); ln(16f, 5f, 16f, 19f) }
                Symbol.SWAP -> { ln(3f, 7f, 20f, 7f); ln(20f, 7f, 16f, 3f); ln(20f, 7f, 16f, 11f); ln(21f, 17f, 4f, 17f); ln(4f, 17f, 8f, 13f); ln(4f, 17f, 8f, 21f) }
                Symbol.MERGE -> { ln(4f, 21f, 4f, 16f); ln(4f, 16f, 12f, 10f); ln(20f, 21f, 20f, 16f); ln(20f, 16f, 12f, 10f); ln(12f, 10f, 12f, 3f); ln(12f, 3f, 8f, 7f); ln(12f, 3f, 16f, 7f) }
                Symbol.GROUP -> { drawCircle(color, 3f, Offset(9f, 7f), style = line); drawCircle(color, 2.5f, Offset(18f, 9f), style = line); drawArc(color, 180f, 180f, false, Offset(2f, 13f), Size(14f, 14f), style = line); drawArc(color, 220f, 140f, false, Offset(13f, 15f), Size(10f, 10f), style = line) }
                Symbol.COPY -> { drawRoundRect(color, Offset(8f, 7f), Size(12f, 15f), androidx.compose.ui.geometry.CornerRadius(2f), style = line); drawPath(Path().apply { moveTo(15f, 3f); lineTo(5f, 3f); quadraticBezierTo(3f, 3f, 3f, 5f); lineTo(3f, 16f) }, color, style = line) }
                Symbol.SHARE -> { ln(7f, 11f, 17f, 6f); ln(7f, 13f, 17f, 18f); drawCircle(color, 2.5f, Offset(5f, 12f), style = line); drawCircle(color, 2.5f, Offset(19f, 5f), style = line); drawCircle(color, 2.5f, Offset(19f, 19f), style = line) }
                Symbol.INFO -> { drawCircle(color, 9f, Offset(12f, 12f), style = line); drawCircle(color, 1f, Offset(12f, 7f)); ln(12f, 11f, 12f, 17f) }
                Symbol.MORE -> for (i in 0..2) drawCircle(color, 1.8f, Offset(5f + i * 7f, 12f))
                Symbol.BACKSPACE -> { drawPath(Path().apply { moveTo(9f, 5f); lineTo(21f, 5f); lineTo(21f, 19f); lineTo(9f, 19f); lineTo(2f, 12f); close() }, color, style = line); ln(12f, 9f, 17f, 15f); ln(17f, 9f, 12f, 15f) }
                Symbol.PLUS -> { ln(12f, 4f, 12f, 20f); ln(4f, 12f, 20f, 12f) }
                Symbol.CHEVRON -> { ln(9f, 5f, 16f, 12f); ln(16f, 12f, 9f, 19f) }
                Symbol.SIM -> { drawPath(Path().apply { moveTo(8f, 2f); lineTo(19f, 2f); lineTo(19f, 22f); lineTo(5f, 22f); lineTo(5f, 5f); close() }, color, style = line); drawRect(color, Offset(8f, 11f), Size(8f, 7f), style = line); ln(12f, 11f, 12f, 18f); ln(8f, 14.5f, 16f, 14.5f) }
                Symbol.BELL -> { drawPath(Path().apply { moveTo(4f, 17f); quadraticBezierTo(7f, 14f, 7f, 9f); cubicTo(7f, 2f, 17f, 2f, 17f, 9f); quadraticBezierTo(17f, 14f, 20f, 17f); close() }, color, style = line); drawArc(color, 0f, 180f, false, Offset(9f, 17f), Size(6f, 5f), style = line) }
                Symbol.LOCK -> { drawRoundRect(color, Offset(5f, 10f), Size(14f, 12f), androidx.compose.ui.geometry.CornerRadius(2f), style = line); drawArc(color, 180f, 180f, false, Offset(8f, 2f), Size(8f, 12f), style = line); ln(12f, 14f, 12f, 18f) }
                Symbol.ARROW_BACK -> { ln(20f, 12f, 4f, 12f); ln(4f, 12f, 10f, 6f); ln(4f, 12f, 10f, 18f) }
                Symbol.INCOMING -> { ln(18f, 5f, 6f, 17f); ln(6f, 17f, 6f, 8f); ln(6f, 17f, 15f, 17f) }
                Symbol.OUTGOING -> { ln(6f, 19f, 18f, 7f); ln(18f, 7f, 18f, 16f); ln(18f, 7f, 9f, 7f) }
                Symbol.MISSED -> { ln(4f, 7f, 12f, 15f); ln(12f, 15f, 20f, 7f); ln(4f, 7f, 4f, 14f); ln(4f, 7f, 11f, 7f) }
                Symbol.MESSAGE -> {
                    drawPath(Path().apply { moveTo(5f, 3f); lineTo(19f, 3f); quadraticBezierTo(22f, 3f, 22f, 6f); lineTo(22f, 15f); quadraticBezierTo(22f, 18f, 19f, 18f); lineTo(9f, 18f); lineTo(3f, 22f); lineTo(3f, 17f); quadraticBezierTo(2f, 16f, 2f, 14f); lineTo(2f, 6f); quadraticBezierTo(2f, 3f, 5f, 3f); close() }, color, style = line)
                    ln(7f, 8f, 17f, 8f); ln(7f, 12f, 14f, 12f)
                }
                Symbol.STAR, Symbol.STAR_FILLED -> {
                    val star = Path().apply {
                        moveTo(12f, 2f); lineTo(15f, 8.4f); lineTo(22f, 9.3f); lineTo(17f, 14.2f)
                        lineTo(18.3f, 21.2f); lineTo(12f, 17.8f); lineTo(5.7f, 21.2f); lineTo(7f, 14.2f)
                        lineTo(2f, 9.3f); lineTo(9f, 8.4f); close()
                    }
                    if (symbol == Symbol.STAR_FILLED) drawPath(star, color) else drawPath(star, color, style = line)
                }
                Symbol.CAMERA -> {
                    drawPath(Path().apply { moveTo(3f, 7f); lineTo(7f, 7f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(17f, 7f); lineTo(21f, 7f); lineTo(21f, 20f); lineTo(3f, 20f); close() }, color, style = line)
                    drawCircle(color, 4f, Offset(12f, 13f), style = line)
                }
                Symbol.WHATSAPP -> {
                    drawPath(Path().apply { moveTo(4.1f, 17.2f); cubicTo(-1f, 10f, 4f, 2f, 12f, 2f); cubicTo(25f, 2f, 25f, 22f, 12f, 22f); quadraticBezierTo(8f, 22f, 5.6f, 20f); lineTo(2f, 22f); close() }, color, style = line)
                    drawPath(Path().apply { moveTo(8f, 7f); lineTo(10f, 7f); lineTo(11f, 10f); lineTo(9.5f, 11f); quadraticBezierTo(11f, 14f, 13.4f, 14.5f); lineTo(14.5f, 13f); lineTo(17f, 14f); lineTo(17f, 16f); cubicTo(12f, 19f, 5f, 11f, 8f, 7f) }, color, style = line)
                }
                Symbol.TELEGRAM -> {
                    drawPath(Path().apply { moveTo(2f, 10.3f); lineTo(22f, 3f); lineTo(18.3f, 22f); lineTo(11f, 16.2f); lineTo(7.5f, 19f); lineTo(7.5f, 13f); close() }, color, style = line)
                    ln(7.5f, 13f, 17.5f, 7f); ln(11f, 16.2f, 17.5f, 7f)
                }
                Symbol.FLIP -> {
                    drawRoundRect(color, Offset(7f, 3f), Size(10f, 18f), androidx.compose.ui.geometry.CornerRadius(2f), style = line)
                    ln(10f, 18f, 14f, 18f); drawArc(color, 95f, 155f, false, Offset(1f, 5f), Size(22f, 14f), style = line)
                    ln(1.5f, 14f, 1f, 19f); ln(1f, 19f, 6f, 18f)
                }
                Symbol.HAND -> {
                    drawPath(Path().apply { moveTo(7f, 13f); lineTo(7f, 4f); cubicTo(7f, 1f, 11f, 1f, 11f, 4f); lineTo(11f, 10f); lineTo(18f, 11f); quadraticBezierTo(21f, 11.5f, 21f, 15f); lineTo(19f, 22f); lineTo(9f, 22f); lineTo(3f, 15f); cubicTo(1f, 12f, 4f, 10f, 7f, 13f) }, color, style = line)
                }
            }
        }
    }
}
