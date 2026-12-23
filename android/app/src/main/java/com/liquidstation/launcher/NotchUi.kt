package com.liquidstation.launcher

import android.content.Context
import android.graphics.RectF
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liquidstation.notch.MediaState
import com.liquidstation.notch.NotchItem
import com.liquidstation.notch.NotchStateRepository
import com.liquidstation.notch.NotificationPreview
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

enum class NotchDisplayState { PEEK, BANNER, EXPANDED }

private data class CameraGeometry(val diameter: Dp, val centerY: Dp)

private val PEEK_RING_EXTRA_DP = 4.dp
private val CAMERA_CENTER_Y_OFFSET_DP = 0.dp
private val MEDIA_BANNER_WIDTH_DP = 160.dp
private val NOTIF_BANNER_WIDTH_DP = 196.dp

internal data class NotchMetrics(
    val cameraDiameter: Dp,
    val cameraCenterY: Dp,
    val haloDiameter: Dp,
    val compactTop: Dp
)

@Composable
internal fun rememberNotchMetrics(): NotchMetrics {
    var insetsSettled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        insetsSettled = true
    }
    val camera = if (insetsSettled) cameraGeometry() else CameraGeometry(25.dp, 23.dp)
    val haloDiameter = camera.diameter + PEEK_RING_EXTRA_DP
    val compactTop = (camera.centerY + CAMERA_CENTER_Y_OFFSET_DP - haloDiameter / 2f).coerceAtLeast(0.dp)
    return NotchMetrics(
        cameraDiameter = camera.diameter,
        cameraCenterY = camera.centerY,
        haloDiameter = haloDiameter,
        compactTop = compactTop
    )
}

@Composable
private fun cameraGeometry(): CameraGeometry {
    val view = LocalView.current
    val density = LocalDensity.current
    return with(density) {
        val cutout = view.rootWindowInsets?.displayCutout
        val insets = ViewCompat.getRootWindowInsets(view)
        val statusBarHeightPx = insets
            ?.getInsets(WindowInsetsCompat.Type.statusBars())
            ?.top
            ?.toFloat() ?: 0f
        val rect = cutout?.boundingRectTop
        val pathBounds = if (cutout != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            cutout.cutoutPath?.let { path ->
                RectF().also { bounds -> path.computeBounds(bounds, true) }
            }?.takeUnless { it.isEmpty }
        } else {
            null
        }
        // Pure circular cutout path (no bridge up to y = 0): use exact path bounds.
        if (pathBounds != null && pathBounds.top > 1f) {
            val diameterPx = minOf(pathBounds.width(), pathBounds.height())
            if (diameterPx > 0f) {
                return@with CameraGeometry(
                    diameter = diameterPx.toDp().coerceIn(20.dp, 36.dp),
                    centerY = pathBounds.centerY().toDp()
                )
            }
        }
        // ColorOS bridges cutoutPath up to y = 0 and pads boundingRectTop downward.
        // Derive the circular lens diameter from the smaller width/lens dimension and
        // center it on the true status-bar lens center instead of rect.bottom.
        val widthPx = pathBounds?.width()?.takeIf { it > 0f }
            ?: rect?.width()?.toFloat()
            ?: 0f
        if (widthPx > 0f) {
            val rectHeightPx = rect?.height()?.toFloat() ?: 0f
            val diameterPx = if (pathBounds != null) {
                minOf(pathBounds.width(), pathBounds.height())
            } else if (rectHeightPx > widthPx * 1.15f) {
                widthPx
            } else {
                minOf(widthPx, rectHeightPx.takeIf { it > 0f } ?: widthPx)
            }
            var centerYPx = if (statusBarHeightPx > 0f) {
                statusBarHeightPx / 2f
            } else if (rect != null) {
                rect.exactCenterY()
            } else {
                diameterPx / 2f
            }
            if (rect != null) {
                val minCenter = rect.top + diameterPx / 2f
                val maxCenter = rect.bottom - diameterPx / 2f
                if (minCenter <= maxCenter) {
                    centerYPx = centerYPx.coerceIn(minCenter, maxCenter)
                }
            }
            return@with CameraGeometry(
                diameter = diameterPx.toDp().coerceIn(20.dp, 36.dp),
                centerY = centerYPx.toDp()
            )
        }
        CameraGeometry(diameter = 25.dp, centerY = 23.dp)
    }
}

private val NotchRimBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.45f),
        Color.White.copy(alpha = 0.15f)
    )
)

private const val NOTIFICATION_SPOTLIGHT_MS = 9_000L
private const val NOTCH_IDLE_RETRACT_MS = 4_000L

private data class MediaSignature(
    val isActive: Boolean,
    val isPlaying: Boolean,
    val title: String,
    val artist: String,
    val packageName: String
)

private fun compactLabelFor(item: NotchItem): String = when (item) {
    is NotchItem.Media -> item.media.title.ifBlank { "Unknown title" }
    is NotchItem.Notification -> {
        val preview = item.preview
        val title = preview.title.trim()
        val text = preview.text.trim()
        when {
            title.isNotEmpty() && text.isNotEmpty() && text != title -> "$title · $text"
            title.isNotEmpty() -> title
            else -> text
        }
    }
}

@Composable
fun DynamicNotch(
    expanded: Boolean,
    active: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val items by NotchStateRepository.notchItems.collectAsStateWithLifecycle()
    val hasContent = items.isNotEmpty()
    val media = (items.firstOrNull { it is NotchItem.Media } as? NotchItem.Media)?.media
    val metrics = rememberNotchMetrics()

    var displayState by remember { mutableStateOf(NotchDisplayState.PEEK) }
    var interactionVersion by remember { mutableIntStateOf(0) }
    var scrubbingSeekBar by remember { mutableStateOf(false) }
    val bumpInteraction: () -> Unit = { interactionVersion++ }

    val onExpandedChangeLatest by rememberUpdatedState(onExpandedChange)
    val displayStateLatest by rememberUpdatedState(displayState)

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
                    displayState = NotchDisplayState.PEEK
                    onExpandedChangeLatest(false)
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // Keep the public expanded flag and the 3-state camera notch in sync.
    var wasExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) {
        if (expanded) {
            if (hasContent && active) {
                if (displayState != NotchDisplayState.EXPANDED) {
                    displayState = NotchDisplayState.EXPANDED
                    interactionVersion++
                }
            } else {
                onExpandedChangeLatest(false)
            }
        } else if (wasExpanded) {
            displayState = NotchDisplayState.PEEK
        }
        wasExpanded = expanded
    }
    LaunchedEffect(active) {
        if (!active) {
            displayState = NotchDisplayState.PEEK
            onExpandedChangeLatest(false)
        }
    }
    LaunchedEffect(hasContent) {
        if (!hasContent) {
            displayState = NotchDisplayState.PEEK
            onExpandedChangeLatest(false)
        }
    }

    BackHandler(enabled = displayState == NotchDisplayState.EXPANDED && active) {
        displayState = NotchDisplayState.PEEK
        onExpandedChangeLatest(false)
    }

    // Strict empty-state hide: when no media and no allowed notifications exist,
    // render zero notch composables so no idle black dot can ever remain around the lens.
    val renderItems = if (hasContent) items else emptyList()

    val notchPager = rememberPagerState(pageCount = { renderItems.size.coerceAtLeast(1) })
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val latestItems by rememberUpdatedState(renderItems)
    val latestDisplayState by rememberUpdatedState(displayState)
    val latestActive by rememberUpdatedState(active)
    val latestResumed by rememberUpdatedState(isResumed)
    val itemKeys = remember(renderItems) { renderItems.map { it.key } }

    LaunchedEffect(notchPager) {
        snapshotFlow { notchPager.settledPage }.collect { page ->
            val item = latestItems.getOrNull(page) ?: return@collect
            focusedKey = item.key
            if (item is NotchItem.Notification) {
                NotchStateRepository.markNotificationViewed(item.preview.key)
            }
        }
    }

    LaunchedEffect(itemKeys) {
        val current = renderItems
        if (current.isEmpty()) return@LaunchedEffect
        val targetKey = focusedKey
        val targetIndex = if (targetKey != null) current.indexOfFirst { it.key == targetKey } else -1
        if (targetIndex >= 0) {
            if (notchPager.currentPage != targetIndex) notchPager.scrollToPage(targetIndex)
        } else {
            val first = current.first()
            focusedKey = first.key
            if (notchPager.currentPage != 0) notchPager.scrollToPage(0)
            if (first is NotchItem.Notification) {
                NotchStateRepository.markNotificationViewed(first.preview.key)
            }
        }
    }

    // Auto-enter BANNER on play/pause, track change, or a new allowed notification.
    val mediaSignature = media?.let {
        MediaSignature(it.isActive, it.isPlaying, it.title, it.artist, it.packageName)
    }
    val notificationKeys = remember(items) {
        items.mapNotNull { (it as? NotchItem.Notification)?.preview?.key }
    }
    var previousMedia by remember { mutableStateOf<MediaSignature?>(null) }
    var previousNotificationKeys by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(mediaSignature, notificationKeys) {
        val isFirst = previousMedia == null && previousNotificationKeys == null
        val mediaChanged = mediaSignature != null && mediaSignature != previousMedia
        val newNotification = notificationKeys.any { it !in (previousNotificationKeys ?: emptySet()) }
        previousMedia = mediaSignature
        previousNotificationKeys = notificationKeys.toSet()
        if (!hasContent || displayStateLatest == NotchDisplayState.EXPANDED) return@LaunchedEffect
        if (isFirst || mediaChanged || newNotification) {
            displayState = NotchDisplayState.BANNER
            interactionVersion++
        }
    }

    // Spotlight a newly arrived notification while music continues, then glide back.
    var seenNotificationKeys by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(notificationKeys) {
        val previous = seenNotificationKeys
        seenNotificationKeys = notificationKeys.toSet()
        if (previous == null) return@LaunchedEffect
        val newKey = notificationKeys.firstOrNull { it !in previous } ?: return@LaunchedEffect
        val current = latestItems
        val mediaIndex = current.indexOfFirst { it is NotchItem.Media }
        val mediaItem = current.getOrNull(mediaIndex) as? NotchItem.Media ?: return@LaunchedEffect
        val newIndex = current.indexOfFirst { it.key == newKey }
        if (newIndex < 0) return@LaunchedEffect
        if (!mediaItem.media.isPlaying || latestDisplayState == NotchDisplayState.EXPANDED ||
            !latestActive || !latestResumed
        ) return@LaunchedEffect
        if (focusedKey != mediaItem.key && notchPager.currentPage != mediaIndex) return@LaunchedEffect
        focusedKey = newKey
        notchPager.animateScrollToPage(newIndex)
        delay(NOTIFICATION_SPOTLIGHT_MS)
        val latest = latestItems
        val latestMediaIndex = latest.indexOfFirst { it is NotchItem.Media }
        val latestMedia = latest.getOrNull(latestMediaIndex) as? NotchItem.Media ?: return@LaunchedEffect
        val latestNewIndex = latest.indexOfFirst { it.key == newKey }
        if (latestNewIndex < 0) return@LaunchedEffect
        val untouched = focusedKey == newKey && notchPager.currentPage == latestNewIndex
        if (untouched && latestDisplayState != NotchDisplayState.EXPANDED &&
            latestActive && latestMedia.media.isPlaying
        ) {
            focusedKey = latestMedia.key
            notchPager.animateScrollToPage(latestMediaIndex)
        }
    }

    // 4-second idle auto-retract for BANNER and EXPANDED.
    LaunchedEffect(displayState, interactionVersion, scrubbingSeekBar) {
        when (displayState) {
            NotchDisplayState.PEEK -> Unit
            NotchDisplayState.BANNER -> {
                delay(NOTCH_IDLE_RETRACT_MS)
                if (displayStateLatest == NotchDisplayState.BANNER) {
                    displayState = NotchDisplayState.PEEK
                }
            }
            NotchDisplayState.EXPANDED -> {
                if (scrubbingSeekBar) return@LaunchedEffect
                delay(NOTCH_IDLE_RETRACT_MS)
                if (displayStateLatest == NotchDisplayState.EXPANDED) {
                    displayState = NotchDisplayState.PEEK
                    onExpandedChangeLatest(false)
                }
            }
        }
    }

    val density = LocalDensity.current
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val cameraDiameter = metrics.cameraDiameter
    val cameraCenterY = metrics.cameraCenterY
    val haloDiameter = metrics.haloDiameter
    val compactTop = metrics.compactTop
    val peekSize = haloDiameter
    val activeBannerItem = renderItems.getOrNull(notchPager.currentPage) ?: renderItems.firstOrNull()
    val bannerWidth = when (activeBannerItem) {
        is NotchItem.Media -> MEDIA_BANNER_WIDTH_DP
        is NotchItem.Notification -> NOTIF_BANNER_WIDTH_DP
        null -> MEDIA_BANNER_WIDTH_DP
    }.coerceAtMost(screenWidth - 32.dp).coerceAtLeast(haloDiameter)
    val expandedWidth = (screenWidth * 0.92f).coerceIn(300.dp, 344.dp)
    val expandedContentTop = (cameraCenterY + cameraDiameter / 2f + 10.dp - compactTop).coerceAtLeast(0.dp)
    val expandedHeight = expandedContentTop + 158.dp
    val rootHeight = compactTop + expandedHeight + 8.dp

    val emergence = updateTransition(targetState = hasContent, label = "notchEmergence")
    val emergenceSpec = remember { spring<Float>(dampingRatio = 0.82f, stiffness = 420f) }
    val emergeScaleX by emergence.animateFloat(transitionSpec = { emergenceSpec }, label = "emergeScaleX") {
        if (it) 1f else 0f
    }
    val emergeScaleY by emergence.animateFloat(transitionSpec = { emergenceSpec }, label = "emergeScaleY") {
        if (it) 1f else 0f
    }
    val emergeAlpha by emergence.animateFloat(transitionSpec = { emergenceSpec }, label = "emergeAlpha") {
        if (it) 1f else 0f
    }
    if (!hasContent || renderItems.isEmpty()) return

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(rootHeight),
        contentAlignment = Alignment.TopCenter
    ) {
        Box(modifier = Modifier.padding(top = compactTop)) {
                Box(
                    modifier = Modifier.graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                        scaleX = emergeScaleX
                        scaleY = emergeScaleY
                        alpha = emergeAlpha
                    }
                ) {
                    MorphingCameraNotch(
                        displayState = displayState,
                        active = active,
                        hasContent = hasContent,
                        isResumed = isResumed,
                        items = renderItems,
                        pagerState = notchPager,
                        scrubbingSeekBar = scrubbingSeekBar,
                        cameraDiameter = cameraDiameter,
                        haloDiameter = haloDiameter,
                        bannerWidth = bannerWidth,
                        expandedWidth = expandedWidth,
                        expandedHeight = expandedHeight,
                        expandedContentTop = expandedContentTop,
                        onInteraction = bumpInteraction,
                        onScrubbingChange = { scrubbingSeekBar = it },
                        onExpand = {
                            if (hasContent && active) {
                                interactionVersion++
                                displayState = NotchDisplayState.EXPANDED
                                onExpandedChangeLatest(true)
                            }
                        },
                        onCollapse = {
                            displayState = NotchDisplayState.PEEK
                            onExpandedChangeLatest(false)
                        },
                        onLaunchNotification = { preview -> launchNotificationPreview(context, preview) }
                    )
                }
        }
    }
}

@Composable
private fun MorphingCameraNotch(
    displayState: NotchDisplayState,
    active: Boolean,
    hasContent: Boolean,
    isResumed: Boolean,
    items: List<NotchItem>,
    pagerState: PagerState,
    scrubbingSeekBar: Boolean,
    cameraDiameter: Dp,
    haloDiameter: Dp,
    bannerWidth: Dp,
    expandedWidth: Dp,
    expandedHeight: Dp,
    expandedContentTop: Dp,
    onInteraction: () -> Unit,
    onScrubbingChange: (Boolean) -> Unit,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onLaunchNotification: (NotificationPreview) -> Unit
) {
    val mode = updateTransition(targetState = displayState, label = "notchDisplayState")
    val dpSpec = remember { spring<Dp>(dampingRatio = 0.84f, stiffness = 460f) }
    val floatSpec = remember { spring<Float>(dampingRatio = 0.84f, stiffness = 460f) }

    val width by mode.animateDp(transitionSpec = { dpSpec }, label = "notchWidth") { state ->
        when (state) {
            NotchDisplayState.PEEK -> haloDiameter
            NotchDisplayState.BANNER -> bannerWidth
            NotchDisplayState.EXPANDED -> expandedWidth
        }
    }
    val height by mode.animateDp(transitionSpec = { dpSpec }, label = "notchHeight") { state ->
        when (state) {
            NotchDisplayState.PEEK -> haloDiameter
            NotchDisplayState.BANNER -> haloDiameter
            NotchDisplayState.EXPANDED -> expandedHeight
        }
    }
    val cornerRadius by mode.animateDp(transitionSpec = { dpSpec }, label = "notchCorner") { state ->
        when (state) {
            NotchDisplayState.PEEK -> haloDiameter / 2f
            NotchDisplayState.BANNER -> haloDiameter / 2f
            NotchDisplayState.EXPANDED -> 34.dp
        }
    }
    val hitboxExtra by mode.animateDp(transitionSpec = { dpSpec }, label = "notchHitbox") { state ->
        if (state == NotchDisplayState.EXPANDED) 0.dp else 18.dp
    }
    val bannerAlpha = mode.animateFloat(transitionSpec = { floatSpec }, label = "bannerAlpha") { state ->
        if (state == NotchDisplayState.BANNER) 1f else 0f
    }
    val expandedAlpha = mode.animateFloat(transitionSpec = { floatSpec }, label = "expandedAlpha") { state ->
        if (state == NotchDisplayState.EXPANDED) 1f else 0f
    }

    val shape = RoundedCornerShape(cornerRadius)
    val tapInteraction = remember { MutableInteractionSource() }
    val tapEnabled = active && hasContent && displayState != NotchDisplayState.EXPANDED

    Box(
        modifier = Modifier
            .width(width)
            .height(height + hitboxExtra)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    onInteraction()
                }
            }
            .clickable(
                enabled = tapEnabled,
                interactionSource = tapInteraction,
                indication = null,
                onClick = onExpand
            )
    ) {
        Box(
            modifier = Modifier
                .size(width = width, height = height)
                .graphicsLayer { transformOrigin = TransformOrigin(0.5f, 0.5f) }
                .clip(shape)
                .drawWithContent {
                    val rPx = cornerRadius.toPx()
                    val strokePx = 1.dp.toPx()
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.68f),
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
            contentAlignment = Alignment.Center
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = active && hasContent && displayState != NotchDisplayState.PEEK &&
                    items.size > 1 && !scrubbingSeekBar,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val item = items.getOrNull(page) ?: return@HorizontalPager
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = bannerAlpha.value }
                    ) {
                        BannerPageContent(
                            item = item,
                            cameraDiameter = cameraDiameter,
                            haloDiameter = haloDiameter,
                            active = active && displayState == NotchDisplayState.BANNER,
                            isResumed = isResumed
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = expandedAlpha.value }
                            .padding(
                                start = 18.dp,
                                end = 18.dp,
                                top = expandedContentTop,
                                bottom = 12.dp
                            )
                    ) {
                        when (item) {
                            is NotchItem.Media -> ExpandedMediaContent(
                                media = item.media,
                                isExpanded = displayState == NotchDisplayState.EXPANDED,
                                isResumed = isResumed,
                                waveAnimating = displayState == NotchDisplayState.EXPANDED &&
                                    item.media.isPlaying && isResumed && active,
                                spinning = displayState == NotchDisplayState.EXPANDED &&
                                    item.media.isPlaying && isResumed && active,
                                controlsEnabled = displayState == NotchDisplayState.EXPANDED && active,
                                onScrubbingChange = onScrubbingChange,
                                onDismiss = {
                                    NotchStateRepository.dismissMedia()
                                    onCollapse()
                                }
                            )
                            is NotchItem.Notification -> ExpandedNotificationContent(
                                preview = item.preview,
                                enabled = displayState == NotchDisplayState.EXPANDED && active,
                                onClick = { onLaunchNotification(item.preview) }
                            )
                        }
                    }
                }
            }

        }
    }
}

@Composable
private fun BannerPageContent(
    item: NotchItem,
    cameraDiameter: Dp,
    haloDiameter: Dp,
    active: Boolean,
    isResumed: Boolean
) {
    val artSizeDp = (haloDiameter - 8.dp).coerceIn(18.dp, 26.dp).value.roundToInt()
    val compactTextStyle = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
    Row(
        modifier = Modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 5.dp),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (item) {
                is NotchItem.Media -> {
                    CircleArt(
                        image = item.media.albumArt,
                        sizeDp = artSizeDp,
                        fallback = CircleArtFallback.MUSIC_NOTE
                    )
                }
                is NotchItem.Notification -> {
                    CircleArt(image = item.preview.smallIcon, sizeDp = artSizeDp)
                }
            }
        }
        Spacer(Modifier.width(cameraDiameter + 8.dp))
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(end = 9.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (item) {
                is NotchItem.Media -> {
                    if (item.media.isPlaying) {
                        PlayingIndicator(
                            isPlaying = true,
                            animate = active && isResumed,
                            sizeDp = 12
                        )
                    } else {
                        PauseGlyph(sizeDp = 10)
                    }
                }
                is NotchItem.Notification -> {
                    Text(
                        text = compactLabelFor(item).ifBlank { item.preview.appName }.ifBlank { "Notification" },
                        color = Color.White.copy(alpha = 0.90f),
                        fontFamily = InterFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                        style = compactTextStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PauseGlyph(sizeDp: Int = 10) {
    Canvas(modifier = Modifier.size(sizeDp.dp)) {
        val tint = Color.White.copy(alpha = 0.92f)
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.22f, h * 0.14f),
            size = Size(w * 0.20f, h * 0.72f),
            cornerRadius = CornerRadius(w * 0.05f)
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.58f, h * 0.14f),
            size = Size(w * 0.20f, h * 0.72f),
            cornerRadius = CornerRadius(w * 0.05f)
        )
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
    NotchStateRepository.dismissNotification(preview.key)
}

@Composable
private fun ExpandedMediaContent(
    media: MediaState,
    isExpanded: Boolean,
    isResumed: Boolean,
    waveAnimating: Boolean,
    spinning: Boolean,
    controlsEnabled: Boolean,
    onScrubbingChange: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SpinningVinylDisc(
                    albumArt = media.albumArt,
                    spinning = spinning
                )
                Spacer(Modifier.width(16.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = if (!media.isPlaying) 24.dp else 0.dp)
                ) {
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
                    Spacer(Modifier.height(6.dp))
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
            Spacer(Modifier.height(2.dp))
            WavySeekBar(
                media = media,
                isExpanded = isExpanded,
                lifecycleResumed = isResumed,
                waveAnimating = waveAnimating,
                enabled = controlsEnabled,
                onScrubbingChange = onScrubbingChange
            )
        }
        // Subtle dismiss is only offered while paused; playing sessions stay alive in PEEK.
        if (!media.isPlaying) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(28.dp)
                    .clickable(
                        enabled = controlsEnabled,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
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
}

@Composable
private fun ExpandedNotificationContent(
    preview: NotificationPreview,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircleArt(image = preview.smallIcon, sizeDp = 48)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = preview.appName.ifBlank { "Notification" },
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



