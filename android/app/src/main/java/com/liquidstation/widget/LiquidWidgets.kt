package com.liquidstation.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.BatteryManager
import android.text.format.DateFormat
import android.view.View
import android.widget.RemoteViews
import com.liquidstation.LiquidGlassPrefs
import com.liquidstation.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

internal data class WidgetSpec(val name: Int, val size: String, val provider: Class<out StationWidget>)
internal val gallery = listOf(
    WidgetSpec(R.string.name_hero, "4×2", FlutedHeroClockWidget::class.java),
    WidgetSpec(R.string.name_stack, "1×2", FlutedStackedClockWidget::class.java),
    WidgetSpec(R.string.name_analog, "2×2", SakuraAnalogClockWidget::class.java),
    WidgetSpec(R.string.name_calendar, "2×2", FlutedCalendarDotsWidget::class.java),
    WidgetSpec(R.string.name_world, "4×1", FlutedWorldClocksWidget::class.java),
    WidgetSpec(R.string.name_battery, "2×2", FlutedBatteryAlarmWidget::class.java),
    WidgetSpec(R.string.name_controls, "2×2", FlutedControlCapsuleWidget::class.java),
    WidgetSpec(R.string.name_sun, "2×1", FlutedSunTimesWidget::class.java),
)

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
            manager.updateAppWidget(id, views(context, id))
        }
    }

    final override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val owned = manager.getAppWidgetIds(ComponentName(context, javaClass))
        for (id in owned) if (id in ids) manager.updateAppWidget(id, views(context, id))
    }

    internal fun views(context: Context, id: Int) = RemoteViews(context.packageName, layout).apply {
        render(context, id)
    }

    protected open fun RemoteViews.render(context: Context, id: Int) {
        bind(context, id, R.id.widget_root, Tap.ALARMS)
    }
}

class FlutedStackedClockWidget : StationWidget(R.layout.widget_stack)
class SakuraAnalogClockWidget : StationWidget(R.layout.widget_analog)

class FlutedHeroClockWidget : StationWidget(R.layout.widget_hero) {
    override fun RemoteViews.render(context: Context, id: Int) {
        bind(context, id, R.id.widget_root, Tap.ALARMS)
        bind(context, id, R.id.charge_pill, Tap.BATTERY)
        battery(context, false)
    }
}

class FlutedBatteryAlarmWidget : StationWidget(R.layout.widget_battery) {
    override fun RemoteViews.render(context: Context, id: Int) {
        bind(context, id, R.id.widget_root, Tap.REFRESH)
        bind(context, id, R.id.settings, Tap.BATTERY)
        bind(context, id, R.id.alarm_pill, Tap.ALARMS)
        battery(context, true)
    }
}

private fun RemoteViews.battery(context: Context, detailed: Boolean) {
    val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = context.getSystemService(BatteryManager::class.java)
        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    val charging = when (sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, 0)) {
        BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> true
        else -> false
    }
    val alarm = context.getSystemService(AlarmManager::class.java).nextAlarmClock
    val pattern = if (DateFormat.is24HourFormat(context)) "EEE HH:mm" else "EEE h:mm a"
    setTextViewText(R.id.alarm, alarm?.let {
        Instant.ofEpochMilli(it.triggerTime).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern))
    } ?: "No alarm")
    setTextViewText(R.id.charge, if (level in 0..100) "$level%" else "—")
    setImageViewResource(R.id.charge_dot, if (charging) R.drawable.widget_dot_amber else R.drawable.widget_dot_aqua)
    if (!detailed) return
    val plugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    val source = when (plugged) {
        BatteryManager.BATTERY_PLUGGED_AC -> "AC"
        BatteryManager.BATTERY_PLUGGED_USB -> "USB"
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
        else -> "Power"
    }
    setTextViewText(R.id.status, when {
        charging && level == 100 -> "Full · $source"
        charging -> "Charging · $source"
        plugged != 0 -> "Paused · $source"
        else -> "On battery · Tap to refresh"
    })
    val bitmap = Bitmap.createBitmap(280, 16, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val color = context.getColor(if (charging) R.color.amber else R.color.aqua)
    repeat(20) {
        paint.color = if (it < (level / 5f).roundToInt()) color else 0x33FFFFFF
        canvas.drawRoundRect(it * 14f, 0f, it * 14f + 10.5f, 16f, 6f, 6f, paint)
    }
    setImageViewBitmap(R.id.segments, bitmap)
}

class FlutedCalendarDotsWidget : StationWidget(R.layout.widget_calendar) {
    override fun onDeleted(context: Context, ids: IntArray) {
        val prefs = LiquidGlassPrefs.preferences(context)
        val owned = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, javaClass))
        ids.filterNot { it in owned }.forEach { prefs.edit().remove("year_$it").apply() }
    }

    override fun RemoteViews.render(context: Context, id: Int) {
        bind(context, id, R.id.widget_root, Tap.CALENDAR_MODE)
        bind(context, id, R.id.open_calendar, Tap.CALENDAR)
        val year = LiquidGlassPrefs.preferences(context).getBoolean("year_$id", false)
        val date = LocalDate.now()
        val locale = Locale.getDefault()
        val day = if (year) date.dayOfYear else date.dayOfMonth
        val total = if (year) date.lengthOfYear() else date.lengthOfMonth()
        setTextViewText(R.id.mode, if (year) "YEAR" else date.month.getDisplayName(TextStyle.FULL, locale).uppercase(locale))
        setTextViewText(R.id.today, if (year) "${(100f * day / total).roundToInt()}%" else "$day")
        setTextViewText(R.id.caption, if (year) "D$day / $total" else date.dayOfWeek.getDisplayName(TextStyle.FULL, locale))
        setViewVisibility(R.id.weekdays, if (year) View.GONE else View.VISIBLE)
        val bitmap = Bitmap.createBitmap(320, 220, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0xEBFFFFFF.toInt()
            strokeWidth = 2.2f
        }
        val columns = if (year) 24 else 7
        val offset = if (year) 0 else date.withDayOfMonth(1).dayOfWeek.value - 1
        val rows = (offset + total + columns - 1) / columns
        val colWidth = 320f / columns
        val rowHeight = 220f / rows
        val radius = minOf(colWidth, rowHeight) * if (year) 0.28f else 0.27f
        for (i in 1..total) {
            val pos = offset + i - 1
            val x = (pos % columns + 0.5f) * colWidth
            val y = (pos / columns + 0.5f) * rowHeight
            if (i == day) {
                paint.color = 0x4D8CE6FF
                canvas.drawCircle(x, y, radius * 1.75f, paint)
                paint.color = context.getColor(R.color.aqua)
                canvas.drawCircle(x, y, radius, paint)
                canvas.drawCircle(x, y, radius * 1.24f, ring)
            } else {
                paint.color = if (i < day) 0xB3E6F4FF.toInt() else 0x33FFFFFF
                canvas.drawCircle(x, y, radius, paint)
            }
        }
        setImageViewBitmap(R.id.matrix, bitmap)
    }
}

internal val defaults = listOf("Europe/London", "America/New_York", "Asia/Tokyo")

class FlutedWorldClocksWidget : StationWidget(R.layout.widget_world) {
    override fun RemoteViews.render(context: Context, id: Int) {
        bind(context, id, R.id.widget_root, Tap.ALARMS)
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

class FlutedSunTimesWidget : StationWidget(R.layout.widget_sun) {
    override fun RemoteViews.render(context: Context, id: Int) {
        val prefs = LiquidGlassPrefs.preferences(context)
        val lat = prefs.getString("sun_lat", null)?.toDoubleOrNull()
        val lon = prefs.getString("sun_lon", null)?.toDoubleOrNull()
        val ready = lat != null && lon != null
        setViewVisibility(R.id.sun_pair, if (ready) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.unset, if (ready) View.GONE else View.VISIBLE)
        bind(context, id, R.id.widget_root, if (ready) Tap.SUN else Tap.STUDIO)
        if (lat == null || lon == null) return
        val now = java.time.ZonedDateTime.now()
        val city = prefs.getString("sun_label", "")
        setContentDescription(R.id.sun_pair, "Sun times for $city in device time")
        fun event(rise: Boolean, time: Int, hint: Int) {
            val at = SunCalculator.nextLocalEvent(now, lat, lon, rise)
            val totalMinutes = at?.let { java.time.Duration.between(now.toInstant(), it).toMinutes().coerceAtLeast(0L) }
            setTextViewText(time, at?.atZone(now.zone)?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: "—")
            setTextViewText(hint, when {
                totalMinutes == null -> "No event"
                totalMinutes >= 60L -> "in ${totalMinutes / 60}h ${totalMinutes % 60}m"
                else -> "in ${totalMinutes}m"
            })
        }
        event(true, R.id.rise, R.id.rise_hint)
        event(false, R.id.set, R.id.set_hint)
    }
}
