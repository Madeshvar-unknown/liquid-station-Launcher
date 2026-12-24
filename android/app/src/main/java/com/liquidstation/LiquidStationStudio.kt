package com.liquidstation

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liquidstation.launcher.InterFont
import com.liquidstation.launcher.smokedLiquidGlass
import com.liquidstation.widget.*
import java.time.ZoneId

private val aqua = Color(0xFF8CE6FF)
private val card = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).smokedLiquidGlass(22.dp)

@Composable
internal fun LiquidStationStudio(
    launcherEnabled: Boolean,
    needsDndAccess: Boolean,
    onLauncherToggle: (Boolean) -> Unit,
    onApplyWallpaper: () -> Unit,
    onDndAccess: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { LiquidGlassPrefs.preferences(context) }
    var zones by remember { mutableStateOf((0..3).any { LiquidGlassPrefs.glassEnabled(context, it) }) }
    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF15283C), Color(0xFF090F19))))
            .safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Liquid Station Studio", color = Color.White, fontFamily = InterFont,
            fontWeight = FontWeight.SemiBold, fontSize = 28.sp)
        StudioAction("Apply Live Wallpaper", onApplyWallpaper)
        Heading("Widget gallery")
        gallery.forEach { spec ->
            Row(card.padding(horizontal = 14.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(spec.size, color = aqua, fontFamily = InterFont, fontSize = 12.sp,
                    modifier = Modifier.background(Color(0x198CE6FF), RoundedCornerShape(12.dp)).padding(6.dp))
                Text(stringResource(spec.name), fontFamily = InterFont, fontSize = 14.sp, color = Color.White,
                    modifier = Modifier.weight(1f).padding(start = 10.dp))
                TextButton(onClick = {
                    val manager = AppWidgetManager.getInstance(context)
                    val pinned = runCatching {
                        manager.isRequestPinAppWidgetSupported &&
                            manager.requestPinAppWidget(ComponentName(context, spec.provider), null, null)
                    }.getOrDefault(false)
                    if (!pinned) Toast.makeText(context, "Long-press Home → Widgets → Liquid Station", Toast.LENGTH_LONG).show()
                }) { Text("Add to Home", fontFamily = InterFont, fontSize = 12.sp, color = aqua) }
            }
        }
        Heading("Quick config")
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        var canWriteSettings by remember { mutableStateOf(Settings.System.canWrite(context)) }
        DisposableEffect(lifecycle) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    canWriteSettings = Settings.System.canWrite(context)
                    FlutedControlCapsuleWidget().refresh(context)
                }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        var third by remember { mutableStateOf(slot3(context)) }
        StudioAction("Control slot 3  ·  ${third.label}   ↻") {
            third = Slot3.entries[(third.ordinal + 1) % Slot3.entries.size]
            prefs.edit().putString("slot3", third.name).apply()
            FlutedControlCapsuleWidget().refresh(context)
        }
        var fourth by remember { mutableStateOf(slot(context)) }
        StudioAction("Control slot 4  ·  ${fourth.label}   ↻") {
            fourth = Slot.entries[(fourth.ordinal + 1) % Slot.entries.size]
            prefs.edit().putString("slot4", fourth.name).apply()
            FlutedControlCapsuleWidget().refresh(context)
        }
        if (needsDndAccess) StudioAction("DND Access", onDndAccess)
        if (fourth == Slot.ROTATE && !canWriteSettings) {
            StudioAction("Modify System Settings (for Auto-Rotate)") {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
                    )
                }.onFailure {
                    runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)) }
                }
            }
        }
        StudioAction("Test Water Ripple") { LiquidRippleBus.emit(.5f, .65f) }
        Toggle("Launcher Mode", launcherEnabled, onLauncherToggle)
        Toggle("Experimental Wallpaper Blur Zones", zones) {
            zones = it
            LiquidGlassPrefs.setZones(context, it)
        }
        Heading("Sun location · device time")
        var label by rememberSaveable { mutableStateOf(prefs.getString("sun_label", "").orEmpty()) }
        var lat by rememberSaveable { mutableStateOf(prefs.getString("sun_lat", "").orEmpty()) }
        var lon by rememberSaveable { mutableStateOf(prefs.getString("sun_lon", "").orEmpty()) }
        Field("City", label) { label = it.take(28) }
        Field("Latitude (−90 to 90)", lat) { lat = it }
        Field("Longitude (−180 to 180)", lon) { lon = it }
        StudioAction("Save sun location") {
            val valid = lat.toDoubleOrNull()?.let { it in -90.0..90.0 } == true &&
                lon.toDoubleOrNull()?.let { it in -180.0..180.0 } == true
            if (valid) {
                prefs.edit().putString("sun_lat", lat).putString("sun_lon", lon)
                    .putString("sun_label", label.trim()).apply()
                FlutedSunTimesWidget().refresh(context)
            }
            Toast.makeText(context, if (valid) "Location saved" else "Check latitude and longitude", Toast.LENGTH_SHORT).show()
        }
        Heading("World clocks · time zone IDs")
        var cities by rememberSaveable {
            mutableStateOf(defaults.mapIndexed { i, default -> prefs.getString("zone_$i", default) ?: default })
        }
        cities.forEachIndexed { index, value ->
            Field("Zone ${index + 2}", value) { input ->
                cities = cities.toMutableList().apply { set(index, input) }
            }
        }
        StudioAction("Save world clocks") {
            val available = ZoneId.getAvailableZoneIds()
            val valid = cities.all { it.trim() in available }
            if (valid) {
                val edit = prefs.edit()
                cities.forEachIndexed { i, zone -> edit.putString("zone_$i", zone.trim()) }
                edit.apply()
                FlutedWorldClocksWidget().refresh(context)
            }
            Toast.makeText(context, if (valid) "Zones saved" else "Use time zone IDs such as Asia/Tokyo", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun Field(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontFamily = InterFont, color = Color.White),
        label = { Text(label, fontFamily = InterFont) })
}

@Composable
private fun Heading(label: String) {
    Text(label, color = aqua, fontFamily = InterFont, fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(card.toggleable(value, role = Role.Switch, onValueChange = change).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontFamily = InterFont, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(value, null)
    }
}

@Composable
private fun StudioAction(label: String, onClick: () -> Unit) {
    Text(label, color = Color.White, fontFamily = InterFont, fontWeight = FontWeight.Medium,
        fontSize = 15.sp, modifier = card.clickable(onClick = onClick).padding(18.dp))
}
