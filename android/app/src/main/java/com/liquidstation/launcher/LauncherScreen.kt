package com.liquidstation.launcher

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liquidstation.notch.NotchPreferences
import com.liquidstation.notch.NotchStateRepository
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val PAGE_COUNT = 2

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LauncherScreen(
    isWallpaperActive: Boolean,
    isHomeLaunch: Boolean,
    drawerResetSignal: Int,
    onApplyWallpaper: () -> Unit,
    onScrollOffset: (Float) -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val pagerState = rememberPagerState(pageCount = { PAGE_COUNT })
    var quickSettingsOpen by remember { mutableStateOf(false) }
    var notchAppsOpen by remember { mutableStateOf(false) }
    var notchExpanded by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var apps by remember { mutableStateOf(emptyList<AppEntry>()) }
    var appsLoaded by remember { mutableStateOf(false) }
    var dock by remember { mutableStateOf(emptyList<DockSlot>()) }

    fun resetDrawerSearch() {
        searchQuery = ""
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }

    LaunchedEffect(Unit) {
        val (loadedApps, loadedDock) = withContext(Dispatchers.IO) {
            NotchPreferences.init(context)
            AppRepository.loadApps(context) to AppRepository.resolveDock(context)
        }
        apps = loadedApps
        dock = loadedDock
        appsLoaded = true
    }

    // Forward only meaningful horizontal page-offset changes to the wallpaper service.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage + pagerState.currentPageOffsetFraction }
            .map { raw ->
                val normalized = (raw / (PAGE_COUNT - 1).toFloat()).coerceIn(0f, 1f)
                (normalized * 200f).roundToInt() / 200f
            }
            .distinctUntilChanged()
            .collect { onScrollOffset(it) }
    }

    LaunchedEffect(pagerState.settledPage) {
        if (pagerState.settledPage == 0) resetDrawerSearch()
    }

    LaunchedEffect(drawerResetSignal) {
        if (drawerResetSignal > 0) resetDrawerSearch()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                notchExpanded = false
                NotchStateRepository.setNotchExpanded(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(notchExpanded) {
        NotchStateRepository.setNotchExpanded(notchExpanded)
    }

    BackHandler(enabled = true) {
        when {
            notchAppsOpen -> notchAppsOpen = false
            quickSettingsOpen -> quickSettingsOpen = false
            pagerState.currentPage > 0 -> scope.launch { pagerState.animateScrollToPage(0) }
            !isHomeLaunch -> onExit()
            else -> Unit
        }
    }

    val horizontalSafeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Horizontal)
    val bottomNavPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val topBarInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val notchMetrics = rememberNotchMetrics()
    val drawerTopPadding = maxOf(
        topBarInset,
        notchMetrics.compactTop + notchMetrics.haloDiameter
    ) + 12.dp
    val dockSlidePx = with(density) { 120.dp.toPx() }

    val notchTransition = updateTransition(targetState = notchExpanded, label = "notch_morph")
    val notchMorphSpec = remember { spring<Float>(dampingRatio = 0.84f, stiffness = 460f) }
    val notchExpandProgress = notchTransition.animateFloat(
        transitionSpec = { notchMorphSpec },
        label = "notchExpandProgress"
    ) { if (it) 1f else 0f }

    val drawerScrimBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.Black.copy(alpha = 0.36f),
                Color.Black.copy(alpha = 0.42f),
                Color.Black.copy(alpha = 0.48f)
            )
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Full-screen translucent scrim fades in only as the user swipes onto Page 2.
        // Offset is read inside graphicsLayer (draw phase) so swiping never recomposes.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val progress = ((pagerState.currentPage + pagerState.currentPageOffsetFraction) /
                        (PAGE_COUNT - 1).toFloat()).coerceIn(0f, 1f)
                    alpha = progress
                }
                .background(drawerScrimBrush)
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(horizontalSafeInsets)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = !quickSettingsOpen && !notchAppsOpen
            ) { page ->
                when (page) {
                    0 -> HomePage(
                        isWallpaperActive = isWallpaperActive,
                        topInset = topBarInset,
                        notchExpandProgress = notchExpandProgress,
                        onApplyWallpaper = onApplyWallpaper,
                        onOpenQuickSettings = { quickSettingsOpen = true },
                        modifier = Modifier.fillMaxSize()
                    )
                    else -> AppDrawerPage(
                        apps = apps,
                        loaded = appsLoaded,
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        topPadding = drawerTopPadding,
                        bottomInset = bottomNavPadding,
                        isActive = pagerState.settledPage == 1 && !quickSettingsOpen && !notchAppsOpen,
                        dimmed = notchExpanded,
                        onListScrolled = { if (notchExpanded) notchExpanded = false },
                        onLaunchApp = { app ->
                            resetDrawerSearch()
                            if (!AppRepository.launchApp(context, app)) {
                                Toast.makeText(context, "Unable to open ${app.label}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            if (notchExpanded && !quickSettingsOpen && !notchAppsOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                notchExpanded = false
                            }
                        }
                )
            }

            if (dock.isNotEmpty()) {
                DockBar(
                    dock = dock,
                    interactive = pagerState.settledPage == 0 && !quickSettingsOpen && !notchAppsOpen,
                    onDockClick = { slot ->
                        if (slot.glyph == DockGlyph.APPS) {
                            scope.launch { pagerState.animateScrollToPage(1) }
                        } else {
                            val intent = slot.intent
                            if (intent == null || !AppRepository.launchIntent(context, intent)) {
                                Toast.makeText(context, "${slot.label} isn't available", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 20.dp, end = 20.dp, bottom = bottomNavPadding + 10.dp)
                        .graphicsLayer {
                            val progress = ((pagerState.currentPage + pagerState.currentPageOffsetFraction) /
                                (PAGE_COUNT - 1).toFloat()).coerceIn(0f, 1f)
                            alpha = (1f - progress).coerceIn(0f, 1f)
                            translationY = progress * dockSlidePx
                        }
                )
            }
        }

        // Direct child of the full-screen root Box so notch y = 0 is physical screen y = 0
        // with no ancestor status-bar, cutout, or scaffold top padding.
        DynamicNotch(
            expanded = notchExpanded,
            active = !quickSettingsOpen && !notchAppsOpen,
            onExpandedChange = { notchExpanded = it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(10f)
        )

        AnimatedVisibility(
            visible = quickSettingsOpen,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
                    .pointerInput(Unit) {
                        detectTapGestures { quickSettingsOpen = false }
                    }
            )
        }

        AnimatedVisibility(
            visible = notchAppsOpen,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.34f))
                    .pointerInput(Unit) {
                        detectTapGestures { notchAppsOpen = false }
                    }
            )
        }

        AnimatedVisibility(
            visible = notchAppsOpen,
            enter = slideInVertically { it / 3 } + fadeIn(),
            exit = slideOutVertically { it / 3 } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(horizontalSafeInsets)
                .padding(bottom = bottomNavPadding)
        ) {
            NotchAppsSheet(
                apps = apps,
                loaded = appsLoaded,
                onDismiss = { notchAppsOpen = false },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            )
        }

        AnimatedVisibility(
            visible = quickSettingsOpen,
            enter = slideInVertically { it / 3 } + fadeIn(),
            exit = slideOutVertically { it / 3 } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(horizontalSafeInsets)
                .padding(bottom = bottomNavPadding)
        ) {
            QuickSettingsPanel(
                isWallpaperActive = isWallpaperActive,
                apps = apps,
                onApplyWallpaper = {
                    quickSettingsOpen = false
                    onApplyWallpaper()
                },
                onOpenDrawer = {
                    quickSettingsOpen = false
                    scope.launch { pagerState.animateScrollToPage(1) }
                },
                onOpenNotchApps = {
                    quickSettingsOpen = false
                    notchAppsOpen = true
                },
                onOpenNotificationAccess = {
                    quickSettingsOpen = false
                    try {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    } catch (_: Exception) {
                        Toast.makeText(
                            context,
                            "Unable to open notification access settings",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun DockBar(
    dock: List<DockSlot>,
    interactive: Boolean,
    onDockClick: (DockSlot) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .smokedLiquidGlass(cornerRadius = 30.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (slot in dock) {
            DockButton(slot = slot, enabled = interactive, onClick = { onDockClick(slot) })
        }
    }
}

@Composable
private fun DockButton(slot: DockSlot, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) 0.9f else 1f, label = "dockPress")
    Box(
        modifier = Modifier
            .size(width = 60.dp, height = 52.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(20.dp))
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .semantics {
                contentDescription = slot.label
                role = Role.Button
            },
        contentAlignment = Alignment.Center
    ) {
        DockGlyphIcon(
            glyph = slot.glyph,
            modifier = Modifier.size(24.dp),
            tint = Color.White.copy(alpha = 0.95f)
        )
    }
}

@Composable
private fun QuickSettingsPanel(
    isWallpaperActive: Boolean,
    apps: List<AppEntry>,
    onApplyWallpaper: () -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenNotchApps: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasNotificationAccess by NotchStateRepository.hasNotificationAccess.collectAsStateWithLifecycle()
    val allowedNotchPackages by NotchPreferences.allowedPackages.collectAsStateWithLifecycle()
    val notchAppsSummary = remember(allowedNotchPackages, apps) {
        when {
            allowedNotchPackages.isEmpty() -> "Off · Tap to choose apps"
            allowedNotchPackages.size == 1 -> {
                val pkg = allowedNotchPackages.first()
                apps.firstOrNull { it.packageName == pkg }?.label
                    ?: if (pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b") "WhatsApp"
                    else "1 app enabled"
            }
            else -> "${allowedNotchPackages.size} apps enabled"
        }
    }
    Column(
        modifier = modifier
            .smokedLiquidGlass(cornerRadius = 30.dp, topAlpha = 0.44f, bottomAlpha = 0.56f)
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(36.dp)
                .height(4.dp)
                .background(Color.White.copy(alpha = 0.35f), RoundedCornerShape(2.dp))
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Quick Settings",
            color = Color.White,
            fontFamily = InterFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Liquid Station Wallpaper",
                    color = Color.White,
                    fontFamily = InterFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (isWallpaperActive) "Active on Home & Lock screen" else "Not applied yet",
                    color = Color.White.copy(alpha = 0.72f),
                    fontFamily = InterFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp
                )
            }
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .background(
                        if (isWallpaperActive) Color(0xFF9CE9C0) else Color.White.copy(alpha = 0.35f),
                        CircleShape
                    )
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenNotificationAccess)
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Notification & Media Access",
                    color = Color.White,
                    fontFamily = InterFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (hasNotificationAccess) "Granted · Live music controls ready" else "Tap to enable",
                    color = Color.White.copy(alpha = 0.72f),
                    fontFamily = InterFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp
                )
            }
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .background(
                        if (hasNotificationAccess) Color(0xFF9CE9C0) else Color.White.copy(alpha = 0.35f),
                        CircleShape
                    )
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenNotchApps)
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Notch Apps",
                    color = Color.White,
                    fontFamily = InterFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = notchAppsSummary,
                    color = Color.White.copy(alpha = 0.72f),
                    fontFamily = InterFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp
                )
            }
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .background(
                        if (allowedNotchPackages.isNotEmpty()) Color(0xFF9CE9C0) else Color.White.copy(alpha = 0.35f),
                        CircleShape
                    )
            )
        }
        Spacer(Modifier.height(12.dp))
        GlassPillButton(
            text = if (isWallpaperActive) "Change Live Wallpaper" else "Apply Live Wallpaper",
            onClick = onApplyWallpaper,
            modifier = Modifier.fillMaxWidth(),
            fontSize = 14
        )
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenDrawer)
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Open App Drawer",
                color = Color.White.copy(alpha = 0.86f),
                fontFamily = InterFont,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp
            )
        }
    }
}
