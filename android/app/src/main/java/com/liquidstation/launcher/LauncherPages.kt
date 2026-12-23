package com.liquidstation.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private val InkShadow = Shadow(
    color = Color(0x66051218),
    offset = Offset(0f, 2f),
    blurRadius = 10f
)

@Composable
fun GlassPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    smoked: Boolean = true,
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
            .liquidGlass(cornerRadius = 24.dp, smoked = smoked, rimAlpha = 0.58f, fillAlpha = 0.14f)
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
    onApplyWallpaper: () -> Unit,
    onOpenQuickSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val now by produceState(initialValue = LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            val wait = 60_000L - (System.currentTimeMillis() % 60_000L)
            delay(wait + 120L)
        }
    }
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()) }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEEE · MMMM d", Locale.getDefault()) }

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
                .padding(top = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Slim glass notch placeholder, reserved for Ticket 4's media pill.
            Box(
                modifier = Modifier
                    .width(126.dp)
                    .height(30.dp)
                    .liquidGlass(cornerRadius = 15.dp, smoked = true, rimAlpha = 0.42f, fillAlpha = 0.08f)
            )
            Spacer(Modifier.height(14.dp))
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
                        smoked = true,
                        fontSize = 13
                    )
                }
            }
        }
    }
}

@Composable
fun AppDrawerPage(
    apps: List<AppEntry>,
    loaded: Boolean,
    onLaunchApp: (AppEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(apps, query) {
        val q = query.trim()
        if (q.isEmpty()) apps else apps.filter { it.label.contains(q, ignoreCase = true) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        SearchPill(query = query, onQueryChange = { query = it })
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
                    text = if (query.isBlank()) "No apps found" else "No matches for \"$query\"",
                    color = Color.White.copy(alpha = 0.85f),
                    fontFamily = InterFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    style = TextStyle(shadow = InkShadow)
                )
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(top = 12.dp, bottom = 112.dp, start = 2.dp, end = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(filtered, key = { it.packageName + "/" + it.className }) { app ->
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
            .liquidGlass(cornerRadius = 24.dp, smoked = true, rimAlpha = 0.5f, fillAlpha = 0.12f)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(modifier = Modifier.size(17.dp)) {
            val tint = Color.White.copy(alpha = 0.85f)
            val r = size.minDimension * 0.34f
            drawCircle(
                color = tint,
                radius = r,
                center = Offset(size.width * 0.43f, size.height * 0.43f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = size.minDimension * 0.11f)
            )
            drawLine(
                color = tint,
                start = Offset(size.width * 0.68f, size.height * 0.68f),
                end = Offset(size.width * 0.92f, size.height * 0.92f),
                strokeWidth = size.minDimension * 0.11f,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        }
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TextStyle(
                color = Color.White,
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
                            color = Color.White.copy(alpha = 0.62f),
                            fontFamily = InterFont,
                            fontWeight = FontWeight.Normal,
                            fontSize = 15.sp
                        )
                    }
                    inner()
                }
            }
        )
    }
}

@Composable
private fun AppTile(app: AppEntry, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, label = "appPress")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(18.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .liquidGlass(cornerRadius = 16.dp, smoked = true, rimAlpha = 0.42f, fillAlpha = 0.12f),
            contentAlignment = Alignment.Center
        ) {
            val icon = app.icon
            if (icon != null) {
                val image = remember(icon) { icon.asImageBitmap() }
                Image(
                    bitmap = image,
                    contentDescription = app.label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(42.dp)
                )
            } else {
                Text(
                    text = app.label.take(1).uppercase(Locale.getDefault()),
                    color = Color.White,
                    fontFamily = InterFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = app.label,
            color = Color.White.copy(alpha = 0.95f),
            fontFamily = InterFont,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = TextStyle(shadow = InkShadow),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
