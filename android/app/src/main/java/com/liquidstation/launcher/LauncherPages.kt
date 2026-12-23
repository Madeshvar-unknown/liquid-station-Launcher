package com.liquidstation.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.distinctUntilChanged

private val InkShadow = Shadow(
    color = Color(0x66051218),
    offset = Offset(0f, 2f),
    blurRadius = 10f
)

// Hoisted Page 2 constants: allocated once, never per grid item during scroll.
private val PageTwoTextColor = Color.White
private val PageTwoMutedText = Color(0xB8FFFFFF)
private val AppTileShape = RoundedCornerShape(16.dp)
private val AppTileBrush = Brush.verticalGradient(
    colors = listOf(Color(0x7A061016), Color(0x66061016))
)
private val AppTileBorder = BorderStroke(0.5.dp, Color(0x38FFFFFF))
private val AppIconShape = RoundedCornerShape(11.dp)
private val AppIconBorder = BorderStroke(0.5.dp, Color(0x2EFFFFFF))

@Composable
fun GlassPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fontSize: Int = 14
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, label = "pillPress")
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .smokedLiquidGlass(cornerRadius = 24.dp, topAlpha = 0.30f, bottomAlpha = 0.38f)
            .clip(GlassPillShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            fontFamily = InterFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = fontSize.sp,
            letterSpacing = 0.2.sp,
            style = TextStyle(shadow = InkShadow)
        )
    }
}

@Composable
fun HomePage(
    isWallpaperActive: Boolean,
    topInset: Dp,
    notchExpandProgress: State<Float>,
    onApplyWallpaper: () -> Unit,
    onOpenQuickSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val now by rememberClockNow()
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()) }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEEE · MMMM d", Locale.getDefault()) }
    val clockShiftPx = with(LocalDensity.current) { 28.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { onOpenQuickSettings() })
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = topInset + 74.dp)
                .graphicsLayer {
                    val p = notchExpandProgress.value
                    alpha = (1f - p * 1.5f).coerceIn(0f, 1f)
                    translationY = p * clockShiftPx
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // The compact Dynamic Notch wraps the cutout band above topInset.
            Text(
                text = now.format(timeFormatter),
                color = Color.White,
                fontFamily = InterFont,
                fontWeight = FontWeight.Bold,
                fontSize = 62.sp,
                lineHeight = 66.sp,
                letterSpacing = (-1.4).sp,
                style = TextStyle(
                    shadow = InkShadow,
                    fontFeatureSettings = "tnum"
                )
            )
            Text(
                text = now.format(dateFormatter),
                color = Color.White.copy(alpha = 0.94f),
                fontFamily = InterFont,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                letterSpacing = 0.5.sp,
                style = TextStyle(shadow = InkShadow)
            )
            AnimatedVisibility(
                visible = !isWallpaperActive,
                enter = fadeIn() + scaleIn(initialScale = 0.94f),
                exit = fadeOut() + scaleOut(targetScale = 0.94f)
            ) {
                Box(modifier = Modifier.padding(top = 16.dp)) {
                    GlassPillButton(
                        text = "Apply Live Wallpaper",
                        onClick = onApplyWallpaper,
                        fontSize = 13
                    )
                }
            }
        }
    }
}

/**
 * Event-driven clock: updates on minute ticks and time/timezone changes only while started,
 * and unregisters in onStop so no wakeups or recompositions occur off-Home.
 */
@Composable
private fun rememberClockNow(): State<LocalDateTime> {
    val context = LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    val now = remember { mutableStateOf(LocalDateTime.now()) }
    DisposableEffect(context, lifecycleOwner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                now.value = LocalDateTime.now()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        var registered = false
        fun register() {
            if (registered) return
            ContextCompat.registerReceiver(
                context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
            )
            registered = true
            now.value = LocalDateTime.now()
        }
        fun unregister() {
            if (!registered) return
            try {
                context.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
            registered = false
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> register()
                Lifecycle.Event.ON_STOP -> unregister()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) register()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregister()
        }
    }
    return now
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AppDrawerPage(
    apps: List<AppEntry>,
    loaded: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    topPadding: Dp,
    bottomInset: Dp,
    isActive: Boolean,
    dimmed: Boolean,
    onListScrolled: () -> Unit,
    onLaunchApp: (AppEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val filtered = remember(apps, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) apps else apps.filter { it.label.contains(q, ignoreCase = true) }
    }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val gridState = rememberLazyGridState()
    val latestOnListScrolled by rememberUpdatedState(onListScrolled)
    val contentAlpha = animateFloatAsState(
        targetValue = if (dimmed) 0.35f else 1f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.86f,
            stiffness = 460f
        ),
        label = "drawerDim"
    )

    LaunchedEffect(isActive) {
        if (!isActive) {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
        }
    }

    LaunchedEffect(gridState) {
        snapshotFlow { gridState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling -> if (scrolling) latestOnListScrolled() }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = contentAlpha.value }
            .padding(horizontal = 16.dp)
            .padding(top = topPadding, bottom = 4.dp)
    ) {
        SearchPill(query = searchQuery, onQueryChange = onSearchQueryChange)
        Spacer(Modifier.height(4.dp))
        when {
            !loaded -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(26.dp)
                )
            }
            filtered.isEmpty() -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (searchQuery.isBlank()) "No apps found" else "No matches for \"$searchQuery\"",
                    color = PageTwoTextColor,
                    fontFamily = InterFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                )
            }
            else -> LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(4),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds(),
                contentPadding = PaddingValues(
                    top = 12.dp,
                    bottom = bottomInset + 24.dp,
                    start = 2.dp,
                    end = 2.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(
                    items = filtered,
                    key = { it.componentKey },
                    contentType = { "app_tile" }
                ) { app ->
                    AppTile(app = app, onClick = { onLaunchApp(app) })
                }
            }
        }
    }
}

@Composable
private fun SearchPill(query: String, onQueryChange: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .smokedLiquidGlass(cornerRadius = 24.dp, topAlpha = 0.34f, bottomAlpha = 0.42f)
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(modifier = Modifier.size(17.dp)) {
            val tint = Color.White.copy(alpha = 0.85f)
            val r = size.minDimension * 0.34f
            drawCircle(
                color = tint,
                radius = r,
                center = Offset(size.width * 0.43f, size.height * 0.43f),
                style = Stroke(width = size.minDimension * 0.11f)
            )
            drawLine(
                color = tint,
                start = Offset(size.width * 0.68f, size.height * 0.68f),
                end = Offset(size.width * 0.92f, size.height * 0.92f),
                strokeWidth = size.minDimension * 0.11f,
                cap = StrokeCap.Round
            )
        }
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TextStyle(
                color = PageTwoTextColor,
                fontFamily = InterFont,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp
            ),
            cursorBrush = SolidColor(Color.White),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search apps",
                            color = PageTwoMutedText,
                            fontFamily = InterFont,
                            fontWeight = FontWeight.Normal,
                            fontSize = 15.sp
                        )
                    }
                    inner()
                }
            }
        )
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable { onQueryChange("") }
                    .semantics { contentDescription = "Clear search" },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(13.dp)) {
                    val tint = Color.White.copy(alpha = 0.85f)
                    val width = 1.6.dp.toPx()
                    drawLine(
                        color = tint,
                        start = Offset(0f, 0f),
                        end = Offset(size.width, size.height),
                        strokeWidth = width,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = tint,
                        start = Offset(size.width, 0f),
                        end = Offset(0f, size.height),
                        strokeWidth = width,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
private fun AppTile(app: AppEntry, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppTileShape)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .background(AppTileBrush, AppTileShape)
                .border(AppTileBorder, AppTileShape),
            contentAlignment = Alignment.Center
        ) {
            val icon = app.icon
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(AppIconShape)
                        .border(AppIconBorder, AppIconShape)
                )
            } else {
                Text(
                    text = app.label.take(1).uppercase(Locale.getDefault()),
                    color = PageTwoTextColor,
                    fontFamily = InterFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = app.label,
            color = PageTwoTextColor,
            fontFamily = InterFont,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
