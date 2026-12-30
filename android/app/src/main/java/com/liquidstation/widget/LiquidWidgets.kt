package com.liquidstation.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.*
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.liquidstation.LiquidGlassPrefs
import com.liquidstation.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.*

internal data class WidgetSpec(val name: Int, val preview: Int, val create: () -> StationWidget) {
    val provider get() = create().javaClass
    val fullWidth get() = name == R.string.name_hero || name == R.string.name_world || name == R.string.name_week || name == R.string.name_news
    val short get() = name in listOf(R.string.name_focus, R.string.name_media, R.string.name_sun, R.string.name_world)
    val narrow get() = name == R.string.name_stack
}

internal val gallery = listOf(
    WidgetSpec(R.string.name_note, R.drawable.preview_note, ::LiquidNoteWidget),
    WidgetSpec(R.string.name_desk, R.drawable.preview_desk, ::LiquidDeskWidget),
    WidgetSpec(R.string.name_week, R.drawable.preview_week, ::LiquidWeekWidget),
    WidgetSpec(R.string.name_news, R.drawable.preview_news, ::LiquidNewsWidget),
    WidgetSpec(R.string.name_bloom, R.drawable.preview_bloom, ::LiquidBloomWidget),
    WidgetSpec(R.string.name_luna, R.drawable.preview_luna, ::LiquidLunaWidget),
    WidgetSpec(R.string.name_vinyl, R.drawable.preview_vinyl, ::LiquidVinylWidget),
    WidgetSpec(R.string.name_matrix, R.drawable.preview_matrix, ::LiquidMatrixDateWidget),
    WidgetSpec(R.string.name_water, R.drawable.preview_water, ::LiquidWaterWidget),
    WidgetSpec(R.string.name_vault, R.drawable.preview_vault, ::LiquidVaultWidget),
    WidgetSpec(R.string.name_hero, R.drawable.preview_hero, ::FlutedHeroClockWidget),
    WidgetSpec(R.string.name_calendar, R.drawable.preview_calendar, ::FlutedCalendarDotsWidget),
    WidgetSpec(R.string.name_battery, R.drawable.preview_battery, ::FlutedBatteryAlarmWidget),
    WidgetSpec(R.string.name_controls, R.drawable.preview_controls, ::FlutedControlCapsuleWidget),
    WidgetSpec(R.string.name_streak, R.drawable.preview_streak, ::LiquidStreakHeatmapWidget),
    WidgetSpec(R.string.name_world, R.drawable.preview_world, ::FlutedWorldClocksWidget),
    WidgetSpec(R.string.name_analog, R.drawable.preview_analog, ::SakuraAnalogClockWidget),
    WidgetSpec(R.string.name_orbital, R.drawable.preview_orbital, ::LiquidOrbitalClockWidget),
    WidgetSpec(R.string.name_focus, R.drawable.preview_focus, ::LiquidFocusTimerWidget),
    WidgetSpec(R.string.name_sun, R.drawable.preview_sun, ::FlutedSunTimesWidget),
    WidgetSpec(R.string.name_media, R.drawable.preview_media, ::LiquidMediaBarWidget),
    WidgetSpec(R.string.name_stack, R.drawable.preview_stack, ::FlutedStackedClockWidget)
)

internal fun refreshWidgets(context: Context) {
    gallery.forEach { it.create().refresh(context) }
    Maddy.refresh(context)
}

abstract class StationWidget(private val layout: Int) : AppWidgetProvider() {
    final override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_DATE_CHANGED,
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> refresh(context)
            else -> super.onReceive(context, intent)
        }
    }

    internal fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        for (id in manager.getAppWidgetIds(ComponentName(context, javaClass))) {
            manager.updateAppWidget(id, views(context, id, manager.getAppWidgetOptions(id)))
        }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        for (id in ids) {
            LiquidGlassPrefs.forget(context, id)
            LiquidGlassPrefs.preferences(context).edit().remove("year_$id").apply()
        }
    }

    final override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val owned = manager.getAppWidgetIds(ComponentName(context, javaClass))
        for (id in owned) if (id in ids) manager.updateAppWidget(id, views(context, id, manager.getAppWidgetOptions(id)))
    }

    final override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        if (manager.getAppWidgetInfo(id)?.provider != ComponentName(context, javaClass)) return
        LiquidGlassPrefs.forget(context, id)
        manager.updateAppWidget(id, views(context, id, options))
    }

    @Suppress("DEPRECATION")
    private fun views(context: Context, id: Int, options: Bundle): RemoteViews {
        val sizes = if (Build.VERSION.SDK_INT >= 31) {
            options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                .orEmpty().filter { it.width > 0 && it.height > 0 }.distinct().take(16)
        } else emptyList()
        val landscape = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        fun dimension(key: String) = options.getInt(key).takeIf { it > 0 }?.toFloat() ?: 140f
        val fallback = SizeF(
            dimension(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
            dimension(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        )
        // Keep pixel density comparable across portrait and landscape variants.
        // A small base share protects short controls beside much larger sizes.
        fun weight(size: SizeF) = (size.width * size.height).coerceIn(6000f, 90000f).toDouble()
        val total = sizes.sumOf(::weight)
        fun build(size: SizeF): RemoteViews {
            val pixels = if (sizes.isEmpty()) 90000 else (90000 * weight(size) / total).toInt()
            return content(context, id, size, pixels)
        }
        return if (Build.VERSION.SDK_INT >= 31 && sizes.isNotEmpty()) RemoteViews(sizes.associateWith(::build))
        else build(fallback)
    }

    internal fun preview(context: Context, size: SizeF) =
        content(context, AppWidgetManager.INVALID_APPWIDGET_ID, size, 90000)

    private fun content(context: Context, id: Int, size: SizeF, pixels: Int) =
        RemoteViews(context.packageName, layoutFor(size)).apply {
            val prefs = LiquidGlassPrefs.preferences(context)
            val shell = when (prefs.getString("glass_style", "crystal")) {
                "sakura" -> R.drawable.glass_sakura
                "smoked" -> R.drawable.glass_smoked
                else -> R.drawable.glass_crystal
            }
            setInt(R.id.widget_root, "setBackgroundResource", shell)
            show(R.id.flutes, prefs.getBoolean("glass_flutes_enabled", false))
            render(context, id, size, pixels)
            val armed = id != AppWidgetManager.INVALID_APPWIDGET_ID && LiquidGlassPrefs.allowsFrost(prefs) &&
                prefs.getBoolean("calibrating", false)
            show(R.id.calibrate, armed)
            if (armed) bind(context, id, R.id.calibrate, Tap.CALIBRATE)
        }

    protected open fun layoutFor(size: SizeF) = layout
    protected open fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        bind(context, id, R.id.widget_root, Tap.CLOCK)
    }
}

internal fun RemoteViews.show(id: Int, visible: Boolean) =
    setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)

// Match the weighted art rows in the RemoteViews layouts. Labels reserve a small
// base height and take a share of the remaining space when the host grows.
internal fun artHeight(height: Float, padding: Float, reserved: Float = 16f, share: Float = .82f) =
    ((height - 2 * padding - reserved) * share).coerceAtLeast(1f)

// The host parcels every responsive variant together. Split 360,000 bytes across them.
internal fun surface(w: Float, h: Float, pixels: Int, maxW: Int = 380, maxH: Int = 380): Bitmap {
    val width = w.coerceAtLeast(1f)
    val height = h.coerceAtLeast(1f)
    val scale = minOf(maxW / width, maxH / height, sqrt(pixels / (width * height)))
    return Bitmap.createBitmap((width * scale).toInt().coerceAtLeast(1),
        (height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
}

internal fun ink(context: Context, weight: Int = 600) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = Typeface.create(context.resources.getFont(R.font.inter_variable), weight, false)
    fontFeatureSettings = "tnum"
    textAlign = Paint.Align.CENTER
    color = Color.WHITE
}

internal const val AQUA = 0xFF8CE6FF.toInt()
internal const val AMBER = 0xFFFFD27D.toInt()

class FlutedStackedClockWidget : StationWidget(R.layout.widget_stack)
class SakuraAnalogClockWidget : StationWidget(R.layout.widget_analog)
class LiquidOrbitalClockWidget : StationWidget(R.layout.widget_orbital)

class FlutedHeroClockWidget : StationWidget(R.layout.widget_hero) {
    override fun layoutFor(size: SizeF) = when {
        size.width < 225 || size.height < 96 -> R.layout.widget_hero_small
        size.height >= 188 -> R.layout.widget_hero_large
        else -> R.layout.widget_hero
    }

    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        bind(context, id, R.id.widget_root, Tap.CLOCK)
        val layout = layoutFor(size)
        val battery = Battery(context)
        setImageViewResource(R.id.charge_dot, if (battery.charging) R.drawable.widget_dot_amber else R.drawable.widget_dot_aqua)
        if (layout == R.layout.widget_hero_small) return
        bind(context, id, R.id.charge_pill, Tap.BATTERY)
        bind(context, id, R.id.alarm, Tap.ALARMS)
        setTextViewText(R.id.alarm, battery.alarm)
        setTextViewText(R.id.charge, battery.label)
        if (layout == R.layout.widget_hero_large) {
            val date = LocalDate.now()
            setTextViewText(R.id.day, "D${date.dayOfYear} / ${date.lengthOfYear()}")
            setProgressBar(R.id.progress, date.lengthOfYear(), date.dayOfYear, false)
            setTextViewText(R.id.next_sun, solar(context)?.nextLabel ?: "Set sun city")
            bind(context, id, R.id.next_sun, Tap.WEATHER)
        }
    }
}

private class Battery(context: Context) {
    private val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    val label = if (level in 0..100) "$level%" else "—"
    val charging = when (sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, 0)) {
        BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> true
        else -> false
    }
    val temp = sticky?.takeIf { it.hasExtra(BatteryManager.EXTRA_TEMPERATURE) }
        ?.let { "${it.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f} °C" } ?: "— °C"
    val health = when (sticky?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Hot"
        BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
        BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Overvoltage"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
        else -> "Unknown"
    }
    val alarm = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.let {
        val pattern = if (DateFormat.is24HourFormat(context)) "EEE HH:mm" else "EEE h:mm a"
        Instant.ofEpochMilli(it.triggerTime).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern))
    } ?: "No alarm"
}

class FlutedBatteryAlarmWidget : StationWidget(R.layout.widget_battery) {
    override fun layoutFor(size: SizeF) =
        if (size.width >= 220 && size.width > size.height * 1.35f) R.layout.widget_battery_wide else R.layout.widget_battery

    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        bind(context, id, R.id.widget_root, Tap.BATTERY)
        bind(context, id, R.id.alarm, Tap.ALARMS)
        val b = Battery(context)
        val wide = layoutFor(size) == R.layout.widget_battery_wide
        if (wide) {
            setTextViewText(R.id.status, if (b.charging) "Charging" else "On battery")
            setTextViewText(R.id.temp, b.temp)
            setTextViewText(R.id.health, "Health · ${b.health}")
            bind(context, id, R.id.health, Tap.BATTERY)
        }
        setTextViewText(R.id.alarm, b.alarm)
        val side = if (wide) min((size.width - 18) / 2, size.height - 18)
            else min(size.width - 18, artHeight(size.height, 9f, reserved = 18f))
        val bitmap = surface(side, side, pixels, 280, 280)
        val c = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.scale(bitmap.width / 100f, bitmap.height / 100f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 6f
        val color = if (b.charging) AMBER else AQUA
        repeat(50) {
            val on = it * 2 < b.level
            p.color = if (on) color else 0x2EFFFFFF
            if (on) p.setShadowLayer(4f, 0f, 0f, color) else p.clearShadowLayer()
            c.drawArc(7f, 7f, 93f, 93f, 120f + it * 6, 4.7f, false, p)
        }
        p.clearShadowLayer()
        p.style = Paint.Style.FILL
        // Keep digits at display resolution even when the host scales the arc bitmap.
        setTextViewText(R.id.gauge_value, b.label)
        val textSize = side * if (b.level == 100) .225f else .28f
        setTextViewTextSize(R.id.gauge_value, android.util.TypedValue.COMPLEX_UNIT_DIP, textSize.coerceIn(6f, 120f))
        p.color = color
        c.drawCircle(50f, 88f, 4f, p)
        setContentDescription(R.id.gauge_value, "${b.label} · ${if (b.charging) "Charging" else "On battery"} · ${b.temp}")
        setImageViewBitmap(R.id.gauge, bitmap)
    }
}

class FlutedCalendarDotsWidget : StationWidget(R.layout.widget_calendar) {
    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        bind(context, id, R.id.widget_root, Tap.CALENDAR)
        bind(context, id, R.id.mode, Tap.CALENDAR_MODE)
        bind(context, id, R.id.open_calendar, Tap.CALENDAR)
        val year = LiquidGlassPrefs.preferences(context).getBoolean("year_$id", false)
        val date = LocalDate.now()
        val percent = "${(100f * date.dayOfYear / date.lengthOfYear()).roundToInt()}%"
        val month = date.month.getDisplayName(TextStyle.FULL, Locale.getDefault()).uppercase()
        setTextViewText(R.id.mode, if (year) "YEAR · ${date.year}" else month)
        setTextViewText(R.id.today, if (year) percent else date.dayOfMonth.toString())
        val bitmap = surface(size.width - 18, artHeight(size.height, 9f), pixels)
        val c = Canvas(bitmap)
        val p = ink(context)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val wide = size.width >= 220 && size.width >= size.height * 1.45f
        val grid = if (wide) w * .58f else w
        if (!year || wide) {
            val offset = date.withDayOfMonth(1).dayOfWeek.value - 1
            val rows = (offset + date.lengthOfMonth() + 6) / 7
            val cellW = grid / 7
            val cellH = h / (rows + 1)
            val radius = min(cellW, cellH) * .28f
            p.textSize = radius * 2.1f
            for (i in 0..6) c.drawText("MTWTFSS"[i].toString(), (i + .5f) * cellW, cellH * .72f, p)
            for (i in 1..date.lengthOfMonth()) {
                val pos = offset + i - 1
                val x = (pos % 7 + .5f) * cellW
                val y = (pos / 7 + 1.5f) * cellH
                if (i == date.dayOfMonth) {
                    p.color = 0x688CE6FF
                    c.drawCircle(x, y, radius * 1.72f, p)
                    p.color = AQUA
                    c.drawCircle(x, y, radius, p)
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = radius * .21f
                    p.color = Color.WHITE
                    c.drawCircle(x, y, radius * 1.19f, p)
                    p.style = Paint.Style.FILL
                } else {
                    p.color = if (i < date.dayOfMonth) 0xEBF2FAFF.toInt() else 0x72FFFFFF
                    c.drawCircle(x, y, radius, p)
                }
            }
        }
        if (year || wide) {
            val left = if (wide) grid else 0f
            val cx = (left + w) / 2
            val r = min((w - left) * .39f, h * .32f)
            val cy = h * .39f
            p.style = Paint.Style.STROKE
            p.strokeWidth = r * .13f
            p.color = 0x35FFFFFF
            c.drawCircle(cx, cy, r, p)
            p.color = AQUA
            c.drawArc(cx-r, cy-r, cx+r, cy+r, -90f, 360f * date.dayOfYear / date.lengthOfYear(), false, p)
            p.color = Color.WHITE
            p.style = Paint.Style.FILL
            p.textSize = r * .63f
            c.drawText(percent, cx, cy + r * .22f, p)
            p.textSize = r * .38f
            c.drawText("D${date.dayOfYear} / ${date.lengthOfYear()}", cx, h * .91f, p)
        }
        setImageViewBitmap(R.id.matrix, bitmap)
    }
}

internal val defaults = listOf("Europe/London", "America/New_York", "Asia/Tokyo")

class FlutedWorldClocksWidget : StationWidget(R.layout.widget_world) {
    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        bind(context, id, R.id.widget_root, Tap.CLOCK)
        val prefs = LiquidGlassPrefs.preferences(context)
        val cities = intArrayOf(R.id.city1, R.id.city2, R.id.city3)
        val times = intArrayOf(R.id.time1, R.id.time2, R.id.time3)
        defaults.forEachIndexed { index, default ->
            val zone = prefs.getString("zone_$index", default) ?: default
            val name = when (zone) {
                defaults[0] -> "LON"
                defaults[1] -> "NYC"
                defaults[2] -> "TYO"
                else -> zone.substringAfterLast('/').replace('_', ' ').take(6).uppercase()
            }
            setTextViewText(cities[index], name)
            setString(times[index], "setTimeZone", zone)
        }
    }
}
