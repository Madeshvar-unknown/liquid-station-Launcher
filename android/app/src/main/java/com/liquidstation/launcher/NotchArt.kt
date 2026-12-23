package com.liquidstation.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun PlayingIndicator(
    isPlaying: Boolean,
    animate: Boolean,
    modifier: Modifier = Modifier,
    sizeDp: Int = 12
) {
    val barPhase: State<Float>? = if (animate && isPlaying) {
        val transition = rememberInfiniteTransition(label = "notchBars")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            label = "notchBarPhase"
        )
    } else {
        null
    }
    Canvas(modifier = modifier.size(sizeDp.dp)) {
        val phase = barPhase?.value
        val barWidth = size.width * 0.22f
        val gap = (size.width - barWidth * 3f) / 2f
        val fractions = if (phase != null) {
            floatArrayOf(
                0.35f + 0.65f * abs(sin((phase * 2.0 + 0.0) * PI)).toFloat(),
                0.35f + 0.65f * abs(sin((phase * 2.0 + 0.33) * PI)).toFloat(),
                0.35f + 0.65f * abs(sin((phase * 2.0 + 0.66) * PI)).toFloat()
            )
        } else if (isPlaying) {
            floatArrayOf(0.9f, 0.55f, 0.75f)
        } else {
            floatArrayOf(0.35f, 0.35f, 0.35f)
        }
        val alpha = if (isPlaying) 0.92f else 0.55f
        for (i in 0 until 3) {
            val h = size.height * fractions[i]
            val x = i * (barWidth + gap)
            drawRoundRect(
                color = Color.White.copy(alpha = alpha),
                topLeft = androidx.compose.ui.geometry.Offset(x, (size.height - h) / 2f),
                size = androidx.compose.ui.geometry.Size(barWidth, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f)
            )
        }
    }
}

/**
 * Self-contained vinyl disc that owns its rotation Animatable and reads the angle strictly
 * inside graphicsLayer (draw phase) so parent cards never recompose while spinning.
 */
@Composable
internal fun SpinningVinylDisc(
    albumArt: ImageBitmap?,
    spinning: Boolean,
    modifier: Modifier = Modifier
) {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        while (true) {
            angle.animateTo(
                targetValue = angle.value + 360f,
                animationSpec = tween(durationMillis = 12000, easing = LinearEasing)
            )
            angle.snapTo(angle.value % 360f)
        }
    }
    Canvas(
        modifier = modifier
            .size(84.dp)
            .graphicsLayer { rotationZ = angle.value }
    ) {
        val radius = size.minDimension / 2f
        val centerPoint = center
        drawCircle(color = Color(0xF00A0D11), radius = radius)
        drawCircle(
            color = Color.White.copy(alpha = 0.13f),
            radius = radius - size.minDimension * 0.012f,
            style = Stroke(width = size.minDimension * 0.018f)
        )
        val grooveAlphas = floatArrayOf(0.05f, 0.08f, 0.07f, 0.05f)
        for (i in grooveAlphas.indices) {
            val grooveRadius = radius * (0.86f - i * 0.085f)
            drawCircle(
                color = Color.White.copy(alpha = grooveAlphas[i]),
                radius = grooveRadius,
                style = Stroke(width = size.minDimension * 0.012f)
            )
        }
        val artDiameter = size.minDimension * 0.56f
        val artRadius = artDiameter / 2f
        if (albumArt != null) {
            val clip = Path().apply {
                addOval(
                    androidx.compose.ui.geometry.Rect(
                        center = centerPoint,
                        radius = artRadius
                    )
                )
            }
            clipPath(clip) {
                drawImage(
                    image = albumArt,
                    dstOffset = IntOffset(
                        (centerPoint.x - artRadius).roundToInt(),
                        (centerPoint.y - artRadius).roundToInt()
                    ),
                    dstSize = IntSize(artDiameter.roundToInt(), artDiameter.roundToInt())
                )
            }
        } else {
            drawCircle(color = Color(0xFF2A3A46), radius = artRadius)
            drawCircle(color = Color.White.copy(alpha = 0.08f), radius = artRadius * 0.84f)
            drawMusicNoteGlyph(
                center = centerPoint,
                glyphSize = artRadius * 1.25f,
                color = Color.White.copy(alpha = 0.86f)
            )
        }
        drawCircle(color = Color(0xFF07090C), radius = size.minDimension * 0.055f)
        drawCircle(color = Color.White.copy(alpha = 0.65f), radius = size.minDimension * 0.018f)
    }
}

@Composable
internal fun NotchControlButton(
    kind: NotchControlKind,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics {
                contentDescription = description
                role = Role.Button
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(20.dp)) {
            drawControlGlyph(kind)
        }
    }
}

internal enum class NotchControlKind { PREVIOUS, PLAY, PAUSE, NEXT }

private fun DrawScope.drawControlGlyph(kind: NotchControlKind) {
    val tint = Color.White.copy(alpha = 0.96f)
    val w = size.width
    val h = size.height
    when (kind) {
        NotchControlKind.PLAY -> {
            val path = Path().apply {
                moveTo(w * 0.30f, h * 0.16f)
                lineTo(w * 0.82f, h * 0.50f)
                lineTo(w * 0.30f, h * 0.84f)
                close()
            }
            drawPath(path, tint)
        }
        NotchControlKind.PAUSE -> {
            drawRoundRect(
                color = tint,
                topLeft = androidx.compose.ui.geometry.Offset(w * 0.26f, h * 0.18f),
                size = androidx.compose.ui.geometry.Size(w * 0.18f, h * 0.64f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f)
            )
            drawRoundRect(
                color = tint,
                topLeft = androidx.compose.ui.geometry.Offset(w * 0.56f, h * 0.18f),
                size = androidx.compose.ui.geometry.Size(w * 0.18f, h * 0.64f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f)
            )
        }
        NotchControlKind.PREVIOUS -> {
            drawRoundRect(
                color = tint,
                topLeft = androidx.compose.ui.geometry.Offset(w * 0.20f, h * 0.20f),
                size = androidx.compose.ui.geometry.Size(w * 0.13f, h * 0.60f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.04f)
            )
            val path = Path().apply {
                moveTo(w * 0.80f, h * 0.20f)
                lineTo(w * 0.38f, h * 0.50f)
                lineTo(w * 0.80f, h * 0.80f)
                close()
            }
            drawPath(path, tint)
        }
        NotchControlKind.NEXT -> {
            drawRoundRect(
                color = tint,
                topLeft = androidx.compose.ui.geometry.Offset(w * 0.67f, h * 0.20f),
                size = androidx.compose.ui.geometry.Size(w * 0.13f, h * 0.60f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.04f)
            )
            val path = Path().apply {
                moveTo(w * 0.20f, h * 0.20f)
                lineTo(w * 0.62f, h * 0.50f)
                lineTo(w * 0.20f, h * 0.80f)
                close()
            }
            drawPath(path, tint)
        }
    }
}

internal enum class CircleArtFallback { DOT, MUSIC_NOTE }

@Composable
internal fun CircleArt(
    image: ImageBitmap?,
    sizeDp: Int,
    modifier: Modifier = Modifier,
    fallback: CircleArtFallback = CircleArtFallback.DOT
) {
    val shape = CircleShape
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.14f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (image != null) {
            Canvas(modifier = Modifier.size(sizeDp.dp)) {
                val d = size.minDimension
                val left = (size.width - d) / 2f
                val top = (size.height - d) / 2f
                clipPath(Path().apply {
                    addOval(androidx.compose.ui.geometry.Rect(left, top, left + d, top + d))
                }) {
                    drawImage(
                        image = image,
                        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                        dstSize = IntSize(d.roundToInt(), d.roundToInt())
                    )
                }
            }
        } else {
            Canvas(modifier = Modifier.size(sizeDp.dp)) {
                when (fallback) {
                    CircleArtFallback.MUSIC_NOTE -> {
                        drawMusicNoteGlyph(
                            center = center,
                            glyphSize = size.minDimension * 0.62f,
                            color = Color.White.copy(alpha = 0.92f)
                        )
                    }
                    CircleArtFallback.DOT -> {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.22f),
                            radius = size.minDimension * 0.18f
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawMusicNoteGlyph(center: Offset, glyphSize: Float, color: Color) {
    val w = glyphSize
    val h = glyphSize
    val left = center.x - w / 2f
    val top = center.y - h / 2f
    val headW = w * 0.30f
    val headH = w * 0.23f
    drawOval(
        color = color,
        topLeft = Offset(left + w * 0.06f, top + h * 0.58f),
        size = Size(headW, headH)
    )
    drawOval(
        color = color,
        topLeft = Offset(left + w * 0.52f, top + h * 0.48f),
        size = Size(headW, headH)
    )
    val stemW = w * 0.09f
    drawRoundRect(
        color = color,
        topLeft = Offset(left + w * 0.29f, top + h * 0.16f),
        size = Size(stemW, h * 0.52f),
        cornerRadius = CornerRadius(stemW / 2f)
    )
    drawRoundRect(
        color = color,
        topLeft = Offset(left + w * 0.75f, top + h * 0.06f),
        size = Size(stemW, h * 0.52f),
        cornerRadius = CornerRadius(stemW / 2f)
    )
    val beam = Path().apply {
        moveTo(left + w * 0.29f, top + h * 0.16f)
        lineTo(left + w * 0.84f, top + h * 0.06f)
        lineTo(left + w * 0.84f, top + h * 0.21f)
        lineTo(left + w * 0.29f, top + h * 0.31f)
        close()
    }
    drawPath(beam, color)
}
