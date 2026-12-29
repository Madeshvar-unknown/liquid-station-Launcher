package com.liquidstation

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.util.SizeF
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import com.liquidstation.launcher.InterFont
import com.liquidstation.widget.CollectionWidget
import com.liquidstation.widget.WidgetSpec
import com.liquidstation.widget.gallery

internal fun LazyListScope.widgetGallery(style: String?, flutes: Boolean) {
    val squares = gallery.filter { !it.fullWidth && !it.short && !it.narrow }
    item { key(style, flutes) { Thumbnail(gallery.single { it.name == R.string.name_hero }) } }
    item { key(style, flutes) { Thumbnail(gallery.single { it.name == R.string.name_week }) } }
    squares.chunked(2).forEachIndexed { i, pair ->
        if (i == 1) item { key(style, flutes) { Thumbnail(gallery.single { it.name == R.string.name_news }) } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { key(style, flutes, it.name) { Thumbnail(it, Modifier.weight(1f)) } }
            }
        }
    }
    item { key(style, flutes) { Thumbnail(gallery.single { it.name == R.string.name_world }) } }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(gallery.single { it.narrow }, Modifier.weight(1f))
            Column(Modifier.weight(1.35f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                gallery.filter { it.short && !it.fullWidth }.forEach { Thumbnail(it) }
            }
        }
    }
}

@Composable
private fun Thumbnail(spec: WidgetSpec, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) .955f else 1f, label = "Glass press")
    val name = stringResource(spec.name)
    val tile = modifier.fillMaxWidth()
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
        .clip(RoundedCornerShape(26.dp))
        .clickable(touches, indication = null, role = Role.Button) { open = true }
    if (!spec.fullWidth) {
        BoxWithConstraints(tile.aspectRatio(when { spec.narrow -> .5f; spec.short -> 2.1f; else -> 1f }).semantics { contentDescription = name }
            .background(Brush.linearGradient(listOf(Color(0xFF5795C7), Color(0xFF958BB9), Color(0xFF348CAE))))) {
            NativePreview(spec, maxWidth.value, maxHeight.value)
        }
    } else {
        // TextClock stays sharp across the whole screen. Only visible rows have attached clocks.
        val height = if (spec.name == R.string.name_world || spec.name == R.string.name_week) 82.dp else 152.dp
        BoxWithConstraints(tile.height(height).semantics { contentDescription = name }
            .background(Brush.linearGradient(listOf(Color(0xFF5095C1), Color(0xFF5578A1), Color(0xFF418FAC))))) {
            NativePreview(spec, maxWidth.value, height.value)
        }
    }
    if (open) WidgetDetail(spec) { open = false }
}

@Composable
private fun WidgetDetail(spec: WidgetSpec, close: () -> Unit) {
    val context = LocalContext.current
    var large by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().background(Color(0xFF102337), RoundedCornerShape(28.dp))
            .verticalScroll(rememberScrollState()).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Compact", "Expanded").forEachIndexed { i, label ->
                    val selected = large == (i == 1)
                    FilterChip(selected, { large = i == 1 },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF8CE6FF)),
                        label = {
                        Text(label, fontFamily = InterFont, color = if (selected) Color.Black else Color.White)
                    })
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF317DA5), Color(0xFFA18BA7),
                    Color(0xFF245774), Color(0xFF0E3848))))
                .animateContentSize().padding(8.dp), contentAlignment = Alignment.Center) {
                val width = minOf(maxWidth.value, when {
                    spec.narrow -> if (large) 148f else 80f
                    large || spec.name == R.string.name_world || spec.name == R.string.name_week || spec.name == R.string.name_news -> 340f
                    else -> 156f
                })
                val height = when {
                    spec.name == R.string.name_world || spec.name == R.string.name_week -> if (large) 115f else 70f
                    spec.name == R.string.name_media || large && spec.name == R.string.name_controls -> 74f
                    spec.name == R.string.name_news -> if (large) 196f else 112f
                    spec.name == R.string.name_hero -> if (large) 210f else 74f
                    spec.short && !large -> 76f
                    large && (spec.narrow || spec.name == R.string.name_analog || spec.name == R.string.name_orbital) -> 242f
                    else -> 150f
                }
                NativePreview(spec, width, height)
            }
            if (CollectionWidget::class.java.isAssignableFrom(spec.provider)) {
                val description = when (spec.name) {
                    R.string.name_bloom -> R.string.desc_bloom
                    R.string.name_luna -> R.string.desc_luna
                    R.string.name_vinyl -> R.string.desc_vinyl
                    R.string.name_matrix -> R.string.desc_matrix
                    R.string.name_water -> R.string.desc_water
                    else -> R.string.desc_vault
                }
                Text(stringResource(description), fontFamily = InterFont, color = Color(0xFFD4ECFF),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = close) { Text("Close", fontFamily = InterFont, color = Color.White) }
                Button(onClick = {
                    val manager = AppWidgetManager.getInstance(context)
                    val requested = runCatching {
                        manager.isRequestPinAppWidgetSupported &&
                            manager.requestPinAppWidget(ComponentName(context, spec.provider), null, null)
                    }.getOrDefault(false)
                    if (requested) close()
                    else Toast.makeText(context, "Long-press Home → Widgets → Liquid Station", Toast.LENGTH_LONG).show()
                }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8CE6FF), contentColor = Color(0xFF102337))) {
                    Text("Add to Home", fontFamily = InterFont)
                }
            }
        }
    }
}

@Composable
private fun NativePreview(spec: WidgetSpec, width: Float, height: Float) {
    // The invalid widget ID suppresses all PendingIntents, including the calibration overlay.
    key(spec.name, width, height) {
        AndroidView(factory = { ctx ->
            val views = spec.create().preview(ctx, SizeF(width, height))
            views.apply(ctx, FrameLayout(ctx))
        }, modifier = Modifier.size(width.dp, height.dp))
    }
}
