package com.liquidstation.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate

@Composable
fun DockGlyphIcon(
    glyph: DockGlyph,
    modifier: Modifier = Modifier,
    tint: Color = Color.White.copy(alpha = 0.95f),
    shadowColor: Color = Color.Black.copy(alpha = 0.38f)
) {
    Canvas(modifier = modifier) {
        val factor = size.minDimension / 24f
        scale(factor, factor, pivot = Offset.Zero) {
            // Subtle dark drop shadow pass so light glyphs stay crisp over bright foreground pebbles.
            translate(left = 0f, top = 1.35f) {
                drawDockGlyph(glyph = glyph, color = shadowColor, strokeWidth = 2.6f)
            }
            drawDockGlyph(glyph = glyph, color = tint, strokeWidth = 1.85f)
        }
    }
}

private fun DrawScope.drawDockGlyph(glyph: DockGlyph, color: Color, strokeWidth: Float) {
    val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (glyph) {
        DockGlyph.PHONE -> {
            val path = Path().apply {
                moveTo(6.8f, 3.6f)
                lineTo(9.4f, 3.6f)
                lineTo(10.8f, 7.4f)
                lineTo(8.9f, 9.2f)
                cubicTo(10.0f, 11.6f, 12.4f, 14.0f, 14.8f, 15.1f)
                lineTo(16.6f, 13.2f)
                lineTo(20.4f, 14.6f)
                lineTo(20.4f, 17.2f)
                cubicTo(20.4f, 18.8f, 19.1f, 20.1f, 17.5f, 19.9f)
                cubicTo(9.9f, 19.2f, 4.8f, 14.1f, 4.1f, 6.5f)
                cubicTo(3.9f, 4.9f, 5.2f, 3.6f, 6.8f, 3.6f)
                close()
            }
            drawPath(path, color, style = stroke)
        }
        DockGlyph.MESSAGES -> {
            drawRoundRect(
                color = color,
                topLeft = Offset(3.2f, 4.6f),
                size = Size(17.6f, 12.2f),
                cornerRadius = CornerRadius(4.2f),
                style = stroke
            )
            val tail = Path().apply {
                moveTo(7.6f, 16.8f)
                lineTo(6.2f, 20.2f)
                lineTo(10.6f, 16.8f)
            }
            drawPath(tail, color, style = stroke)
        }
        DockGlyph.BROWSER -> {
            drawCircle(color = color, radius = 8.4f, center = Offset(12f, 12f), style = stroke)
            drawOval(
                color = color,
                topLeft = Offset(8.1f, 3.6f),
                size = Size(7.8f, 16.8f),
                style = stroke
            )
            drawLine(color, Offset(3.6f, 12f), Offset(20.4f, 12f), strokeWidth = strokeWidth, cap = StrokeCap.Round)
        }
        DockGlyph.CAMERA -> {
            drawRoundRect(
                color = color,
                topLeft = Offset(3.2f, 7.2f),
                size = Size(17.6f, 12.2f),
                cornerRadius = CornerRadius(3.0f),
                style = stroke
            )
            val bump = Path().apply {
                moveTo(8.2f, 7.2f)
                lineTo(9.6f, 4.8f)
                lineTo(14.4f, 4.8f)
                lineTo(15.8f, 7.2f)
            }
            drawPath(bump, color, style = stroke)
            drawCircle(color = color, radius = 3.4f, center = Offset(12f, 13.2f), style = stroke)
        }
        DockGlyph.APPS -> {
            val radius = CornerRadius(1.8f)
            val cell = Size(5.6f, 5.6f)
            val positions = listOf(
                Offset(4.4f, 4.4f), Offset(14.0f, 4.4f),
                Offset(4.4f, 14.0f), Offset(14.0f, 14.0f)
            )
            for (pos in positions) {
                drawRoundRect(color = color, topLeft = pos, size = cell, cornerRadius = radius)
            }
        }
    }
}
