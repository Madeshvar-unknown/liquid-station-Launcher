package com.liquidstation.launcher

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.liquidstation.R

val InterFont = FontFamily(
    Font(R.font.inter_variable, FontWeight.Normal),
    Font(R.font.inter_variable, FontWeight.Medium),
    Font(R.font.inter_variable, FontWeight.SemiBold),
    Font(R.font.inter_variable, FontWeight.Bold)
)

@Composable
fun LiquidLauncherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color.White,
            onPrimary = Color(0xFF0C1A22),
            surface = Color.Transparent,
            onSurface = Color.White,
            background = Color.Transparent,
            onBackground = Color.White
        ),
        typography = MaterialTheme.typography,
        content = content
    )
}

/**
 * Clear Liquid Glass: translucent vertical fill, diagonal specular sheen, crisp rim stroke
 * and a subtle top highlight. Drawn once per size change (no runtime blur passes).
 */
fun Modifier.liquidGlass(
    cornerRadius: Dp,
    smoked: Boolean = false,
    rimAlpha: Float = 0.62f,
    fillAlpha: Float = 0.16f
): Modifier = this.drawWithCache {
    val radiusPx = cornerRadius.toPx()
    val corner = CornerRadius(radiusPx, radiusPx)
    val topFill = if (smoked) Color(0xB30A141A) else Color.White.copy(alpha = fillAlpha + 0.06f)
    val bottomFill = if (smoked) Color(0x730A141A) else Color.White.copy(alpha = (fillAlpha * 0.45f).coerceAtLeast(0.04f))
    val fill = Brush.verticalGradient(listOf(topFill, bottomFill))
    val sheen = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = if (smoked) 0.12f else 0.20f),
            Color.White.copy(alpha = 0.02f),
            Color.Transparent
        ),
        start = Offset(0f, 0f),
        end = Offset(size.width * 0.95f, size.height * 1.1f)
    )
    val rim = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = rimAlpha),
            Color.White.copy(alpha = rimAlpha * 0.16f)
        )
    )
    val strokePx = 1.dp.toPx()
    onDrawWithContent {
        drawRoundRect(brush = fill, cornerRadius = corner)
        drawRoundRect(brush = sheen, cornerRadius = corner)
        drawRoundRect(brush = rim, cornerRadius = corner, style = Stroke(width = strokePx))
        drawLine(
            color = Color.White.copy(alpha = rimAlpha * 0.55f),
            start = Offset(radiusPx * 0.8f, strokePx * 1.15f),
            end = Offset(size.width - radiusPx * 0.8f, strokePx * 1.15f),
            strokeWidth = strokePx * 0.75f,
            cap = StrokeCap.Round
        )
        drawContent()
    }
}

val GlassShape = RoundedCornerShape(28.dp)
val GlassPillShape = RoundedCornerShape(percent = 50)
