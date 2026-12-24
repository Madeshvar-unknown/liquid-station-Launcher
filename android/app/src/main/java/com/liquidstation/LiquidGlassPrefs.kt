package com.liquidstation

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display

object LiquidGlassPrefs {
    const val FILE_NAME = "liquid_glass_prefs"
    const val LAUNCHER_MODE_ENABLED = "launcher_mode_enabled"
    private val defaultRects = listOf(
        "0.05,0.10,0.95,0.28", "0.05,0.31,0.50,0.47", "0.54,0.31,0.95,0.39", ""
    )

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun launcherModeEnabled(context: Context): Boolean =
        preferences(context).getBoolean(LAUNCHER_MODE_ENABLED, false)

    fun glassEnabled(context: Context, slotIndex: Int): Boolean =
        preferences(context).getBoolean("glass_enabled_$slotIndex", slotIndex in 0..2)

    fun glassRect(context: Context, slotIndex: Int): String =
        preferences(context).getString("glass_rect_$slotIndex", defaultRects[slotIndex])
            ?: defaultRects[slotIndex]

    fun glassRadius(context: Context, slotIndex: Int): Float =
        preferences(context).getFloat("glass_radius_$slotIndex", 0.055f)

    fun resetWidgetSlots(context: Context) {
        val edit = preferences(context).edit()
        for (index in defaultRects.indices) {
            edit.putBoolean("glass_enabled_$index", index < 3)
                .putString("glass_rect_$index", defaultRects[index])
                .putFloat("glass_radius_$index", 0.055f)
        }
        edit.apply()
    }

    fun updateRectFromSourceBounds(context: Context, slotIndex: Int, bounds: Rect) {
        if (slotIndex !in defaultRects.indices || bounds.isEmpty) return
        val display = displayBounds(context)
        val screen = Rect(display)
        if (!screen.intersect(bounds)) return
        val rect = listOf(
            (screen.left - display.left) / display.width().toFloat(),
            (screen.top - display.top) / display.height().toFloat(),
            (screen.right - display.left) / display.width().toFloat(),
            (screen.bottom - display.top) / display.height().toFloat()
        )
        preferences(context).edit().putString("glass_rect_$slotIndex", rect.joinToString(",")).apply()
    }

    @Suppress("DEPRECATION")
    private fun displayBounds(context: Context): Rect {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            ?: return Rect()
        val metrics = DisplayMetrics()
        display.getRealMetrics(metrics)
        return Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
    }
}
