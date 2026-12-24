package com.liquidstation

import android.content.Context
import android.content.SharedPreferences

object LiquidGlassPrefs {
    const val FILE_NAME = "liquid_glass_prefs"
    const val LAUNCHER_MODE_ENABLED = "launcher_mode_enabled"
    private val defaultRects = listOf(
        "0.05,0.10,0.95,0.28", "0.05,0.31,0.50,0.47", "0.54,0.31,0.95,0.39", ""
    )

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).also { prefs ->
            val migration = "cleared_default_ghost_zones_v1"
            if (!prefs.getBoolean(migration, false)) {
                val edit = prefs.edit().putBoolean(migration, true)
                defaultRects.indices.forEach { edit.putBoolean("glass_enabled_$it", false) }
                edit.apply()
            }
        }

    fun launcherModeEnabled(context: Context): Boolean =
        preferences(context).getBoolean(LAUNCHER_MODE_ENABLED, false)

    fun glassEnabled(context: Context, slotIndex: Int): Boolean =
        preferences(context).getBoolean("glass_enabled_$slotIndex", false)

    fun glassRect(context: Context, slotIndex: Int): String =
        preferences(context).getString("glass_rect_$slotIndex", defaultRects[slotIndex])
            ?: defaultRects[slotIndex]

    fun glassRadius(context: Context, slotIndex: Int): Float =
        preferences(context).getFloat("glass_radius_$slotIndex", 0.055f)

    fun setZones(context: Context, enabled: Boolean) {
        val edit = preferences(context).edit()
        defaultRects.indices.forEach { edit.putBoolean("glass_enabled_$it", enabled && it < 3) }
        edit.apply()
    }
}
