package com.liquidstation.launcher

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liquidstation.notch.MediaState
import kotlin.math.PI
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlinx.coroutines.delay

internal fun MediaState.currentPositionMs(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
    if (durationMs <= 0L) return 0L
    val elapsed = if (lastPositionUpdateElapsedMs > 0L && playbackSpeed > 0f) {
        ((nowElapsedMs - lastPositionUpdateElapsedMs).coerceAtLeast(0L) * playbackSpeed).toLong()
    } else {
        0L
    }
    return (positionMs + elapsed).coerceIn(0L, durationMs)
}

internal fun formatSeekTime(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
}

@Composable
internal fun WavySeekBar(
    media: MediaState,
    isExpanded: Boolean,
    lifecycleResumed: Boolean,
    waveAnimating: Boolean,
    enabled: Boolean,
    onScrubbingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val durationMs = media.durationMs
    val seekEnabled = enabled && durationMs > 0L
    var scrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    val phase = remember { mutableFloatStateOf(0f) }
    val latestMedia by rememberUpdatedState(media)
    val latestOnScrubbingChange by rememberUpdatedState(onScrubbingChange)

    // Phase advances only while expanded + playing + resumed, and is read in the Canvas draw phase.
    LaunchedEffect(waveAnimating) {
        if (!waveAnimating) {
            phase.floatValue = 0f
            return@LaunchedEffect
        }
        var lastFrame = withFrameNanos { it }
        var accumulated = phase.floatValue
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastFrame = now
                accumulated = (accumulated + dt * 5.2f) % (2f * PI.toFloat() * 512f)
                phase.floatValue = accumulated
            }
        }
    }

    val amplitudeState = animateFloatAsState(
        targetValue = if (waveAnimating) 3.5f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 340f),
        label = "waveAmplitude"
    )
    val thumbScaleState = animateFloatAsState(
        targetValue = if (scrubbing) 1.3f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "seekThumbScale"
    )

    val dragModifier = if (seekEnabled) {
        Modifier.pointerInput(seekEnabled) {
            val padPx = 6.dp.toPx()
            fun fractionAt(x: Float): Float {
                val usable = (size.width - padPx * 2f).coerceAtLeast(1f)
                return ((x - padPx) / usable).coerceIn(0f, 1f)
            }
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val pointerId = down.id
                var fraction = fractionAt(down.position.x)
                scrubbing = true
                scrubFraction = fraction
                latestOnScrubbingChange(true)
                down.consume()
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            val upFraction = fractionAt(change.position.x)
                            change.consume()
                            val target = (upFraction * latestMedia.durationMs)
                                .roundToLong()
                                .coerceIn(0L, latestMedia.durationMs)
                            latestMedia.seekTo(target)
                            break
                        }
                        change.consume()
                        fraction = fractionAt(change.position.x)
                        scrubFraction = fraction
                    }
                } finally {
                    scrubbing = false
                    latestOnScrubbingChange(false)
                }
            }
        }
    } else {
        Modifier
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .then(dragModifier)
        ) {
            val w = size.width
            val h = size.height
            val padPx = 6.dp.toPx()
            val startX = padPx
            val endX = (w - padPx).coerceAtLeast(startX)
            val usable = endX - startX
            val centerY = h / 2f
            val currentFraction = if (scrubbing) {
                scrubFraction
            } else if (durationMs > 0L) {
                (media.currentPositionMs().toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val thumbX = startX + usable * currentFraction
            val trackStroke = 2.dp.toPx()
            val thumbRadius = 4.2.dp.toPx() * thumbScaleState.value

            // Unplayed remaining track with a tiny gap after the thumb.
            val gap = 6.dp.toPx()
            val unplayedStart = thumbX + gap
            if (unplayedStart < endX) {
                drawLine(
                    color = Color.White.copy(alpha = 0.22f),
                    start = Offset(unplayedStart, centerY),
                    end = Offset(endX, centerY),
                    strokeWidth = trackStroke,
                    cap = StrokeCap.Round
                )
            }

            // Active played wavy segment.
            val amplitudePx = amplitudeState.value.dp.toPx()
            val wavelengthPx = 22.dp.toPx()
            if (thumbX > startX + 0.5f) {
                val phaseRad = phase.floatValue
                val path = Path().apply {
                    moveTo(startX, centerY)
                    val step = 2.5.dp.toPx()
                    var x = startX + step
                    while (x < thumbX) {
                        val theta = ((x - startX) / wavelengthPx) * (2f * PI.toFloat()) - phaseRad
                        lineTo(x, centerY + amplitudePx * sin(theta))
                        x += step
                    }
                    val endTheta = ((thumbX - startX) / wavelengthPx) * (2f * PI.toFloat()) - phaseRad
                    lineTo(thumbX, centerY + amplitudePx * sin(endTheta))
                }
                drawPath(
                    path = path,
                    color = Color.White.copy(alpha = 0.22f),
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                )
                val coreBrush = Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFF7DDBFF).copy(alpha = 0.92f),
                        Color(0xFFCBEEFF).copy(alpha = 0.93f),
                        Color.White.copy(alpha = 0.92f)
                    ),
                    startX = startX,
                    endX = thumbX.coerceAtLeast(startX + 1f)
                )
                drawPath(
                    path = path,
                    brush = coreBrush,
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Glowing playhead orb.
            val thumbCenter = Offset(thumbX, centerY)
            drawCircle(
                color = Color(0xFF8FE7FF).copy(alpha = 0.28f),
                radius = thumbRadius * 2.5f,
                center = thumbCenter
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.20f),
                radius = thumbRadius * 1.8f,
                center = thumbCenter
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.96f),
                radius = thumbRadius,
                center = thumbCenter
            )
        }

        SeekTimestamps(
            media = media,
            isExpanded = isExpanded,
            lifecycleResumed = lifecycleResumed,
            scrubbing = scrubbing,
            scrubFraction = scrubFraction
        )
    }
}

@Composable
private fun SeekTimestamps(
    media: MediaState,
    isExpanded: Boolean,
    lifecycleResumed: Boolean,
    scrubbing: Boolean,
    scrubFraction: Float
) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(isExpanded, lifecycleResumed, media.isPlaying) {
        if (!isExpanded || !lifecycleResumed || !media.isPlaying) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            tick++
        }
    }
    val now = remember(tick, media.positionMs, media.lastPositionUpdateElapsedMs, isExpanded, lifecycleResumed) {
        SystemClock.elapsedRealtime()
    }
    val elapsedMs = if (scrubbing) {
        (scrubFraction * media.durationMs).roundToLong().coerceIn(0L, media.durationMs)
    } else {
        media.currentPositionMs(now)
    }
    val timeStyle = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 10.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum"
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = formatSeekTime(elapsedMs),
            color = Color.White.copy(alpha = 0.72f),
            style = timeStyle
        )
        Text(
            text = formatSeekTime(media.durationMs),
            color = Color.White.copy(alpha = 0.52f),
            style = timeStyle
        )
    }
}
