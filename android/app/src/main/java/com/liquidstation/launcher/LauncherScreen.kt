package com.liquidstation.launcher

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val PAGE_COUNT = 2

@Composable
fun LauncherScreen(
    isWallpaperActive: Boolean,
    isHomeLaunch: Boolean,
    onApplyWallpaper: () -> Unit,
    onScrollOffset: (Float) -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { PAGE_COUNT })
    var quickSettingsOpen by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf(emptyList<AppEntry>()) }
    var appsLoaded by remember { mutableStateOf(false) }
    var dock by remember { mutableStateOf(emptyList<DockSlot>()) }

    LaunchedEffect(Unit) {
        val (loadedApps, loadedDock) = withContext(Dispatchers.IO) {
            AppRepository.loadApps(context) to AppRepository.resolveDock(context)
        }
        apps = loadedApps
        dock = loadedDock
        appsLoaded = true
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage + pagerState.currentPageOffsetFraction }
            .map { (it / (PAGE_COUNT - 1).toFloat()).coerceIn(0f, 1f) }
            .distinctUntilChanged()
            .conflate()
            .collect { onScrollOffset(it) }
    }

    BackHandler(enabled = true) {
        when {
            quickSettingsOpen -> quickSettingsOpen = false
            pagerState.currentPage > 0 -> scope.launch { pagerState.animateScrollToPage(0) }
            !isHomeLaunch -> onExit()
            else -> Unit
        }
    }

    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(safeInsets)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = !quickSettingsOpen
            ) { page ->
                when (page) {
                    0 -> HomePage(
                        isWallpaperActive = isWallpaperActive,
                        onApplyWallpaper = onApplyWallpaper,
                        onOpenQuickSettings = { quickSettingsOpen = true },
                        modifier = Modifier.fillMaxSize()
                    )
                    else -> AppDrawerPage(
                        apps = apps,
                        loaded = appsLoaded,
                        onLaunchApp = { app ->
                            if (!AppRepository.launchApp(context, app)) {
                                Toast.makeText(context, "Unable to open ${app.label}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            if (dock.isNotEmpty()) {
                DockBar(
                    dock = dock,
                    currentPage = pagerState.currentPage,
                    onDockClick = { slot ->
                        if (slot.glyph == DockGlyph.APPS) {
                            val target = if (pagerState.currentPage == 1) 0 else 1
                            scope.launch { pagerState.animateScrollToPage(target) }
                        } else {
                            val intent = slot.intent
                            if (intent == null || !AppRepository.launchIntent(context, intent)) {
                                Toast.makeText(context, "${slot.label} isn't available", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }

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
            visible = quickSettingsOpen,
            enter = slideInVertically { it / 3 } + fadeIn(),
            exit = slideOutVertically { it / 3 } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(safeInsets)
        ) {
            QuickSettingsPanel(
                isWallpaperActive = isWallpaperActive,
                onApplyWallpaper = {
                    quickSettingsOpen = false
                    onApplyWallpaper()
                },
                onOpenDrawer = {
                    quickSettingsOpen = false
                    scope.launch { pagerState.animateScrollToPage(1) }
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
    currentPage: Int,
    onDockClick: (DockSlot) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .liquidGlass(cornerRadius = 30.dp, smoked = false, rimAlpha = 0.7f, fillAlpha = 0.14f)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (slot in dock) {
            val active = slot.glyph == DockGlyph.APPS && currentPage == 1
            DockButton(slot = slot, active = active, onClick = { onDockClick(slot) })
        }
    }
}

@Composable
private fun DockButton(slot: DockSlot, active: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, label = "dockPress")
    val base = Modifier
        .size(width = 60.dp, height = 52.dp)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    val highlighted = if (active) {
        base.liquidGlass(cornerRadius = 20.dp, smoked = true, rimAlpha = 0.55f, fillAlpha = 0.10f)
    } else {
        base
    }
    Box(
        modifier = highlighted
            .clip(RoundedCornerShape(20.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics {
                contentDescription = slot.label
                role = Role.Button
            },
        contentAlignment = Alignment.Center
    ) {
        DockGlyphIcon(
            glyph = slot.glyph,
            modifier = Modifier.size(24.dp),
            tint = Color.White.copy(alpha = if (active) 1f else 0.94f)
        )
    }
}

@Composable
private fun QuickSettingsPanel(
    isWallpaperActive: Boolean,
    onApplyWallpaper: () -> Unit,
    onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .liquidGlass(cornerRadius = 30.dp, smoked = true, rimAlpha = 0.62f, fillAlpha = 0.16f)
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
                    color = Color.White.copy(alpha = 0.68f),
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
        Spacer(Modifier.height(16.dp))
        GlassPillButton(
            text = if (isWallpaperActive) "Change Live Wallpaper" else "Apply Live Wallpaper",
            onClick = onApplyWallpaper,
            modifier = Modifier.fillMaxWidth(),
            smoked = false,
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
                color = Color.White.copy(alpha = 0.82f),
                fontFamily = InterFont,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp
            )
        }
    }
}
