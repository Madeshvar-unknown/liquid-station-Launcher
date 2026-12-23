package com.liquidstation.launcher

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liquidstation.notch.MediaState
import com.liquidstation.notch.NotchStateRepository
import com.liquidstation.notch.NotificationPreview
import kotlin.math.abs
import kotlinx.coroutines.delay

private val CompactMinWidth = 148.dp
private val CompactMaxWidth = 264.dp
private val CompactHeight = 38.dp
private val CompactCorner = 19.dp
private val ExpandedHeight = 164.dp
private val ExpandedCorner = 32.dp
private val NotchBoxHeight = 180.dp

private val NotchRimBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.45f),
        Color.White.copy(alpha = 0.15f)
    )
)

@Composable
fun DynamicNotch(
    pagerState: androidx.compose.foundation.pager.PagerState,
    transition: Transition<Boolean>,
    expandProgress: State<Float>,
    expanded: Boolean,
    active: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val media by NotchStateRepository.mediaState.collectAsStateWithLifecycle()
    val notification by NotchStateRepository.notificationPreview.collectAsStateWithLifecycle()
    val hasMedia = media.isActive
    val hasNotification = notification != null
    val hasContent = hasMedia || hasNotification
    val expandedEffective = expanded && hasMedia && active

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var isResumed by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> {
                    isResumed = false
                    onExpandedChange(false)
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(expandedEffective) {
        NotchStateRepository.setNotchExpanded(expandedEffective)
    }
    LaunchedEffect(pagerState.settledPage) {
        if (pagerState.settledPage != 0) onExpandedChange(false)
    }
    LaunchedEffect(active) {
        if (!active) onExpandedChange(false)
    }
    LaunchedEffect(hasContent) {
        if (!hasContent) onExpandedChange(false)
    }

    // Auto-dismiss notification previews after 12 seconds on Page 1.
    LaunchedEffect(notification?.key, pagerState.settledPage) {
        val key = notification?.key ?: return@LaunchedEffect
        if (pagerState.settledPage != 0) return@LaunchedEffect
        delay(12_000L)
        NotchStateRepository.dismissNotificationPreview(key)
    }

    BackHandler(enabled = expandedEffective && active) {
        onExpandedChange(false)
    }

    val slidePx = with(LocalDensity.current) { 36.dp.toPx() }
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val expandedWidth = (screenWidth * 0.92f).coerceIn(300.dp, 344.dp)

    // Fixed-bounds top Box so the rest of Page 1 never re-measures during expand/collapse.
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(NotchBoxHeight)
            .graphicsLayer {
                val progress = ((pagerState.currentPage + pagerState.currentPageOffsetFraction) /
                    (PAGE_COUNT - 1).toFloat()).coerceIn(0f, 1f)
                alpha = (1f - progress).coerceIn(0f, 1f)
                translationY = -progress * slidePx
            },
        contentAlignment = Alignment.TopCenter
    ) {
        if (hasContent) {
            MorphingNotchCapsule(
                transition = transition,
                expandProgress = expandProgress,
                expanded = expandedEffective,
                active = active,
                isResumed = isResumed,
                expandedWidth = expandedWidth,
                media = if (hasMedia) media else null,
                notification = if (!hasMedia) notification else null,
                onExpand = { onExpandedChange(true) },
                onCollapse = { onExpandedChange(false) },
                onLaunchNotification = { preview -> launchNotificationPreview(context, preview) },
                onDismissNotification = { preview ->
                    NotchStateRepository.dismissNotificationPreview(preview.key)
                }
            )
        }
    }
}

@Composable
private fun MorphingNotchCapsule(
    transition: Transition<Boolean>,
    expandProgress: State<Float>,
    expanded: Boolean,
    active: Boolean,
    isResumed: Boolean,
    expandedWidth: Dp,
    media: MediaState?,
    notification: NotificationPreview?,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onLaunchNotification: (NotificationPreview) -> Unit,
    onDismissNotification: (NotificationPreview) -> Unit
) {
    val morphDpSpec = remember { spring<Dp>(dampingRatio = 0.84f, stiffness = 460f) }
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val compactLabel = if (media != null) {
        media.title.ifBlank { "Unknown title" }
    } else if (notification != null) {
        val title = notification.title.trim()
        val text = notification.text.trim()
        when {
            title.isNotEmpty() && text.isNotEmpty() && text != title -> "$title · $text"
            title.isNotEmpty() -> title
            else -> text
        }
    } else {
        ""
    }
    val compactWidth = remember(compactLabel, media != null, textMeasurer, density) {
        val measured = textMeasurer.measure(
            text = AnnotatedString(compactLabel),
            style = TextStyle(
                fontFamily = InterFont,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp
            ),
            maxLines = 1,
            softWrap = false
        )
        val textWidth = with(density) { measured.size.width.toDp() }
        val chrome = if (media != null) 88.dp else 78.dp
        (textWidth + chrome).coerceIn(CompactMinWidth, CompactMaxWidth)
    }
    val width by transition.animateDp(transitionSpec = { morphDpSpec }, label = "notchWidth") {
        if (it) expandedWidth else compactWidth
    }
    val height by transition.animateDp(transitionSpec = { morphDpSpec }, label = "notchHeight") {
        if (it) ExpandedHeight else CompactHeight
    }
    val cornerRadius by transition.animateDp(transitionSpec = { morphDpSpec }, label = "notchCorner") {
        if (it) ExpandedCorner else CompactCorner
    }
    val capsuleShape = RoundedCornerShape(cornerRadius)
    val tapInteraction = remember { MutableInteractionSource() }
    val dismissThreshold = with(density) { 56.dp.toPx() }
    var dragX by remember { mutableFloatStateOf(0f) }

    // Reliable 40.dp-high touch zone while the visual capsule stays 38.dp compact.
    Box(
        modifier = Modifier
            .width(width)
            .heightIn(min = 40.dp)
            .pointerInput(notification?.key) {
                val preview = notification ?: return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { dragX = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount
                    },
                    onDragEnd = {
                        if (abs(dragX) > dismissThreshold) onDismissNotification(preview)
                        dragX = 0f
                    },
                    onDragCancel = { dragX = 0f }
                )
            }
            .clickable(
                enabled = active && !expanded,
                interactionSource = tapInteraction,
                indication = null,
                onClick = {
                    if (media != null) {
                        onExpand()
                    } else if (notification != null) {
                        onLaunchNotification(notification)
                    }
                }
            ),
        contentAlignment = Alignment.TopCenter
    ) {
        Box(
            modifier = Modifier
                .size(width = width, height = height)
                .clip(capsuleShape)
                .drawWithContent {
                    val rPx = cornerRadius.toPx()
                    val strokePx = 1.dp.toPx()
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.56f),
                        cornerRadius = CornerRadius(rPx, rPx)
                    )
                    drawContent()
                    val half = strokePx * 0.5f
                    drawRoundRect(
                        brush = NotchRimBrush,
                        topLeft = Offset(half, half),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius((rPx - half).coerceAtLeast(0f)),
                        style = Stroke(width = strokePx)
                    )
                },
            contentAlignment = Alignment.TopCenter
        ) {
            // Compact row: always mounted, crossfaded strictly inside graphicsLayer.
            Row(
                modifier = Modifier
                    .requiredSize(width = compactWidth, height = CompactHeight)
                    .graphicsLayer {
                        alpha = (1f - expandProgress.value * 1.8f).coerceIn(0f, 1f)
                        translationX = dragX
                    }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (media != null) {
                    CircleArt(image = media.albumArt, sizeDp = 24)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = compactLabel,
                        color = Color.White,
                        fontFamily = InterFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    PlayingIndicator(
                        isPlaying = media.isPlaying,
                        animate = media.isPlaying && isResumed && active,
                        sizeDp = 14
                    )
                } else if (notification != null) {
                    CircleArt(image = notification.smallIcon, sizeDp = 22)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = compactLabel,
                        color = Color.White,
                        fontFamily = InterFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onDismissNotification(notification) }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.size(9.dp)) {
                            val tint = Color.White.copy(alpha = 0.62f)
                            val sw = 1.4.dp.toPx()
                            drawLine(tint, Offset(0f, 0f), Offset(size.width, size.height), sw, StrokeCap.Round)
                            drawLine(tint, Offset(size.width, 0f), Offset(0f, size.height), sw, StrokeCap.Round)
                        }
                    }
                }
            }

            // Expanded unified card: always mounted, crossfaded strictly inside graphicsLayer.
            Box(
                modifier = Modifier
                    .requiredSize(width = expandedWidth, height = ExpandedHeight)
                    .graphicsLayer {
                        alpha = ((expandProgress.value - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    }
                    .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                if (media != null) {
                    ExpandedMediaContent(
                        media = media,
                        spinning = expanded && media.isPlaying && isResumed && active,
                        controlsEnabled = expanded && active
                    )
                } else if (notification != null) {
                    ExpandedNotificationContent(preview = notification)
                }
            }
        }
    }
}

private fun launchNotificationPreview(context: Context, preview: NotificationPreview) {
    var launched = false
    val pending = preview.contentIntent
    if (pending != null) {
        launched = try {
            pending.send()
            true
        } catch (_: Exception) {
            false
        }
    }
    if (!launched) {
        try {
            val fallback = context.packageManager.getLaunchIntentForPackage(preview.packageName)
            if (fallback != null) {
                AppRepository.launchIntent(context, fallback)
            }
        } catch (_: Exception) {
        }
    }
    NotchStateRepository.dismissNotificationPreview(preview.key)
}

@Composable
private fun ExpandedMediaContent(
    media: MediaState,
    spinning: Boolean,
    controlsEnabled: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SpinningVinylDisc(
            albumArt = media.albumArt,
            spinning = spinning
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = media.title.ifBlank { "Unknown title" },
                color = Color.White,
                fontFamily = InterFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = media.artist.ifBlank { "Unknown artist" },
                color = Color.White.copy(alpha = 0.78f),
                fontFamily = InterFont,
                fontWeight = FontWeight.Normal,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NotchControlButton(
                    kind = NotchControlKind.PREVIOUS,
                    description = "Previous track",
                    enabled = controlsEnabled,
                    onClick = media.skipPrevious
                )
                NotchControlButton(
                    kind = if (media.isPlaying) NotchControlKind.PAUSE else NotchControlKind.PLAY,
                    description = if (media.isPlaying) "Pause" else "Play",
                    enabled = controlsEnabled,
                    onClick = media.playPause
                )
                NotchControlButton(
                    kind = NotchControlKind.NEXT,
                    description = "Next track",
                    enabled = controlsEnabled,
                    onClick = media.skipNext
                )
            }
        }
    }
}

@Composable
private fun ExpandedNotificationContent(preview: NotificationPreview) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircleArt(image = preview.smallIcon, sizeDp = 48)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = preview.appName,
                color = Color.White.copy(alpha = 0.65f),
                fontFamily = InterFont,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = preview.title.ifBlank { preview.text },
                color = Color.White,
                fontFamily = InterFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (preview.text.isNotBlank() && preview.text != preview.title) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = preview.text,
                    color = Color.White.copy(alpha = 0.78f),
                    fontFamily = InterFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
