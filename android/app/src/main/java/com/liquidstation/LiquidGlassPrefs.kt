package com.liquidstation

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Rect
import android.view.WindowManager

object LiquidGlassPrefs {
    const val FILE_NAME = "liquid_glass_prefs"
    const val LAUNCHER_MODE_ENABLED = "launcher_mode_enabled"
    private val slots = 0..3

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE).also { prefs ->
            if (!prefs.getBoolean("capsule_v2_defaults_applied", false)) {
                val edit = prefs.edit().putBoolean("capsule_v2_defaults_applied", true)
                    .putString("slot3", "DND").putString("slot4", "MEDIA")
                slots.forEach { edit.putBoolean("glass_enabled_$it", false).remove("glass_rect_$it") }
                edit.apply()
            }
        }

    fun launcherModeEnabled(context: Context) = preferences(context).getBoolean(LAUNCHER_MODE_ENABLED, false)

    // Crystal can never opt into the wallpaper frost pass, including after a restart.
    fun allowsFrost(prefs: SharedPreferences) = when (prefs.getString("glass_style", "crystal")) {
        "sakura", "smoked" -> true
        else -> false
    }

    fun glassEnabled(context: Context, slotIndex: Int): Boolean {
        val prefs = preferences(context)
        if (!allowsFrost(prefs)) return false
        val id = prefs.getInt("glass_widget_$slotIndex", -1)
        return id > 0 && prefs.getBoolean("glass_enabled_$slotIndex", false) &&
            AppWidgetManager.getInstance(context).getAppWidgetInfo(id)?.provider?.packageName == context.packageName
    }

    fun glassRect(context: Context, slotIndex: Int) =
        preferences(context).getString("glass_rect_$slotIndex", null).orEmpty()

    fun glassRadius(context: Context, slotIndex: Int) =
        preferences(context).getFloat("glass_radius_$slotIndex", 0.055f)

    fun forget(context: Context, id: Int) {
        val prefs = preferences(context)
        slots.filter { id == prefs.getInt("glass_widget_$it", -1) }.forEach {
            prefs.edit().putBoolean("glass_enabled_$it", false).remove("glass_widget_$it")
                .remove("glass_rect_$it").apply()
        }
    }

    fun clear(context: Context) {
        val edit = preferences(context).edit().putBoolean("calibrating", false)
        slots.forEach { edit.putBoolean("glass_enabled_$it", false).remove("glass_widget_$it").remove("glass_rect_$it") }
        edit.apply()
    }

    fun capture(context: Context, id: Int, bounds: Rect?): String {
        val prefs = preferences(context)
        if (!allowsFrost(prefs) || !prefs.getBoolean("calibrating", false)) return "Calibration inactive"
        prefs.edit().putBoolean("calibrating", false).apply()
        if (bounds == null || bounds.isEmpty || !StationWallpaperService.firstPage)
            return "Page 1 or widget bounds unavailable. Blur left off."
        val screen = if (android.os.Build.VERSION.SDK_INT >= 30)
            context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        else return "Calibration needs Android 11 or later"
        if (!screen.contains(bounds) || screen.width() >= screen.height()) return "Use portrait Home"
        val slot = slots.firstOrNull { prefs.getInt("glass_widget_$it", -1) == id }
            ?: slots.firstOrNull { !glassEnabled(context, it) } ?: return "Four widgets calibrated"
        val w = screen.width().toFloat()
        val h = screen.height().toFloat()
        val rect = listOf(bounds.left/w, bounds.top/h, bounds.right/w, bounds.bottom/h)
        prefs.edit().putInt("glass_widget_$slot", id).putString("glass_rect_$slot", rect.joinToString(","))
            .putFloat("glass_radius_$slot", 26 * context.resources.displayMetrics.density / w)
            .putBoolean("glass_enabled_$slot", true).apply()
        return "Live blur enabled"
    }
}
