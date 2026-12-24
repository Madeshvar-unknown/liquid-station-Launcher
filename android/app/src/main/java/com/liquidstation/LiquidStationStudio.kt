package com.liquidstation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.liquidstation.launcher.InterFont
import com.liquidstation.launcher.smokedLiquidGlass

@Composable
internal fun LiquidStationStudio(
    launcherEnabled: Boolean,
    needsDndAccess: Boolean,
    onLauncherToggle: (Boolean) -> Unit,
    onApplyWallpaper: () -> Unit,
    onDndAccess: () -> Unit,
    onResetSlots: () -> Unit
) {
    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF15283C), Color(0xFF090F19))))
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Liquid Station Studio", color = Color(0xFFFAFCFF), fontFamily = InterFont,
            fontWeight = FontWeight.SemiBold, fontSize = 30.sp,
            modifier = Modifier.padding(bottom = 8.dp))
        StudioAction("Apply Live Wallpaper", onApplyWallpaper)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).smokedLiquidGlass(22.dp)
                .toggleable(value = launcherEnabled, role = Role.Switch, onValueChange = onLauncherToggle)
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Launcher Mode", color = Color(0xFFFAFCFF), fontFamily = InterFont,
                fontWeight = FontWeight.Medium, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Switch(checked = launcherEnabled, onCheckedChange = null)
        }
        if (needsDndAccess) StudioAction("DND Access", onDndAccess)
        StudioAction("Test Liquid Ripple") { LiquidRippleBus.emit(0.5f, 0.25f) }
        StudioAction("Reset Widget Slots", onResetSlots)
    }
}

@Composable
private fun StudioAction(label: String, onClick: () -> Unit) {
    Text(label, color = Color(0xFFFAFCFF), fontFamily = InterFont,
        fontWeight = FontWeight.Medium, fontSize = 15.sp,
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(22.dp)).smokedLiquidGlass(22.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 18.dp))
}
