package com.liquidstation.launcher

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
 * Shared single-layer Smoked Liquid Glass modifier (no runtime blur passes):
 * translucent dark fill (0.32f top -> 0.40f bottom) + crisp 1.dp white specular rim (0.45f -> 0.15f).
 */
fun Modifier.smokedLiquidGlass(
    cornerRadius: Dp,
    topAlpha: Float = 0.32f,
    bottomAlpha: Float = 0.40f
): Modifier = this.drawWithCache {
    val radiusPx = cornerRadius.toPx()
    val corner = CornerRadius(radiusPx, radiusPx)
    val fill = Brush.verticalGradient(
        colors = listOf(
            Color.Black.copy(alpha = topAlpha),
            Color.Black.copy(alpha = bottomAlpha)
        )
    )
    val rim = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.45f),
            Color.White.copy(alpha = 0.15f)
        )
    )
    val strokePx = 1.dp.toPx()
    onDrawWithContent {
        drawRoundRect(brush = fill, cornerRadius = corner)
        drawRoundRect(brush = rim, cornerRadius = corner, style = Stroke(width = strokePx))
        drawContent()
    }
}

val GlassPillShape = RoundedCornerShape(percent = 50)
