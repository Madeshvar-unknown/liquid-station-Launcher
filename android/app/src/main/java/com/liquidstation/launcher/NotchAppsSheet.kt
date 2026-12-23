package com.liquidstation.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liquidstation.notch.NotchPreferences
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun NotchAppsSheet(
    apps: List<AppEntry>,
    loaded: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val allowed by NotchPreferences.allowedPackages.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val collator = remember { Collator.getInstance(Locale.getDefault()) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { NotchPreferences.init(context) }
    }

    val sortedApps = remember(apps, allowed, query, collator) {
        val q = query.trim()
        val filtered = if (q.isEmpty()) {
            apps
        } else {
            apps.filter {
                it.label.contains(q, ignoreCase = true) ||
                    it.packageName.contains(q, ignoreCase = true)
            }
        }
        filtered.sortedWith { a, b ->
            val aEnabled = a.packageName in allowed
            val bEnabled = b.packageName in allowed
            if (aEnabled != bEnabled) {
                if (aEnabled) -1 else 1
            } else {
                collator.compare(a.label, b.label)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight(0.74f)
            .smokedLiquidGlass(cornerRadius = 30.dp, topAlpha = 0.44f, bottomAlpha = 0.56f)
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(36.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .smokedLiquidGlass(cornerRadius = 2.dp, topAlpha = 0.35f, bottomAlpha = 0.35f)
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Notch Apps",
                    color = Color.White,
                    fontFamily = InterFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Alerts allowed in the Dynamic Notch",
                    color = Color.White.copy(alpha = 0.68f),
                    fontFamily = InterFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        focusManager.clearFocus(force = true)
                        keyboard?.hide()
                        onDismiss()
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "Done",
                    color = Color.White,
                    fontFamily = InterFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .smokedLiquidGlass(cornerRadius = 22.dp, topAlpha = 0.30f, bottomAlpha = 0.36f)
                .padding(start = 14.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Canvas(modifier = Modifier.size(15.dp)) {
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
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(
                    color = Color.White,
                    fontFamily = InterFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                ),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Search apps",
                                color = Color.White.copy(alpha = 0.55f),
                                fontFamily = InterFont,
                                fontWeight = FontWeight.Normal,
                                fontSize = 14.sp
                            )
                        }
                        inner()
                    }
                }
            )
        }
        Spacer(Modifier.height(10.dp))
        when {
            !loaded -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Loading apps…",
                    color = Color.White.copy(alpha = 0.7f),
                    fontFamily = InterFont,
                    fontSize = 13.sp
                )
            }
            sortedApps.isEmpty() -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (query.isBlank()) "No apps found" else "No matches for \"$query\"",
                    color = Color.White.copy(alpha = 0.7f),
                    fontFamily = InterFont,
                    fontSize = 13.sp
                )
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp)
            ) {
                items(items = sortedApps, key = { it.packageName }) { app ->
                    NotchAppRow(
                        app = app,
                        enabled = app.packageName in allowed,
                        onToggle = { checked ->
                            NotchPreferences.setAllowed(context, app.packageName, checked)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun NotchAppRow(
    app: AppEntry,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onToggle(!enabled) }
            .padding(horizontal = 4.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val icon = app.icon
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .smokedLiquidGlass(cornerRadius = 10.dp, topAlpha = 0.28f, bottomAlpha = 0.34f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = app.label.take(1).uppercase(Locale.getDefault()),
                    color = Color.White,
                    fontFamily = InterFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = app.label,
            color = Color.White,
            fontFamily = InterFont,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = enabled,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFF63BBDB),
                uncheckedThumbColor = Color.White.copy(alpha = 0.85f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                uncheckedBorderColor = Color.White.copy(alpha = 0.28f)
            )
        )
    }
}
