package com.liquidstation.widget

import android.content.Context
import android.graphics.*
import android.util.SizeF
import android.widget.RemoteViews
import com.liquidstation.LiquidGlassPrefs
import com.liquidstation.R
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.min

internal fun solar(context: Context): SolarDay? {
    val prefs = LiquidGlassPrefs.preferences(context)
    val lat = prefs.getString("sun_lat", null)?.toDoubleOrNull() ?: return null
    val lon = prefs.getString("sun_lon", null)?.toDoubleOrNull() ?: return null
    return SolarDay(ZonedDateTime.now(), lat, lon)
}

internal class SolarDay(private val now: ZonedDateTime, private val lat: Double, private val lon: Double) {
    private val rise = SunCalculator.nextLocalEvent(now, lat, lon, true)
    private val set = SunCalculator.nextLocalEvent(now, lat, lon, false)
    private val next = listOfNotNull(rise, set).minOrNull()
    private val format = DateTimeFormatter.ofPattern("HH:mm")
    private fun time(at: Instant?) = at?.atZone(now.zone)?.format(format) ?: "—"
    val sunrise = "↑ ${time(rise)}"
    val sunset = "↓ ${time(set)}"
    val nextLabel = when (next) {
        null -> "No transition"
        rise -> "Sunrise ${time(next)}"
        else -> "Sunset ${time(next)}"
    }
    val hint = when (next?.atZone(now.zone)?.toLocalDate()) {
        now.toLocalDate() -> "Next: Today"
        now.toLocalDate().plusDays(1) -> "Next: Tomorrow"
        else -> "—"
    }

    fun draw(bitmap: Bitmap) {
        val c = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val radius = min(w, h) * .065f
        val start = now.toLocalDate().atStartOfDay(now.zone)
        val seconds = start.plusDays(1).toEpochSecond() - start.toEpochSecond()
        fun x(t: Float) = radius * 2 + (w - 4 * radius) * t
        fun y(at: ZonedDateTime) = h * (.5f - .4f * (SunCalculator.elevation(at, lat, lon) * 2 / PI).toFloat())
        p.color = 0x80FFFFFF.toInt()
        p.strokeWidth = 1.5f
        c.drawLine(0f, h/2, w, h/2, p)
        val daylight = LinearGradient(0f, 0f, w, 0f, AMBER, 0xFFFF8FA3.toInt(), Shader.TileMode.CLAMP)
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = radius * .52f
        var previous = y(start)
        for (i in 1..96) {
            val current = y(start.plusSeconds(seconds * i / 96))
            p.color = 0xB899A5FF.toInt()
            p.shader = if (current < h / 2) daylight else null
            c.drawLine(x((i-1)/96f), previous, x(i/96f), current, p)
            previous = current
        }
        p.shader = null
        p.color = if (y(now) < h / 2) AMBER else 0xFFBFC9FF.toInt()
        p.setShadowLayer(radius, 0f, 0f, p.color)
        c.drawCircle(x((now.toEpochSecond() - start.toEpochSecond()).toFloat() / seconds), y(now), radius, p)
    }
}

// Retain the installed provider component so existing Home placements survive upgrades.
class FlutedSunTimesWidget : SolarArcWidget()

open class SolarArcWidget : StationWidget(R.layout.widget_sun) {
    override fun layoutFor(size: SizeF) = if (size.height < 100) R.layout.widget_sun_small else R.layout.widget_sun

    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        val configured = solar(context)
        val day = configured ?: if (id == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID) {
            // Illustrate the curve when the user has not configured an offline city yet.
            SolarDay(ZonedDateTime.now(java.time.ZoneOffset.UTC).withHour(10), 0.0, 0.0)
        } else null
        show(R.id.sun_pair, day != null)
        show(R.id.unset, day == null)
        bind(context, id, R.id.widget_root, if (day == null) Tap.STUDIO else Tap.WEATHER)
        bind(context, id, R.id.next_event, Tap.SUN)
        if (day == null) return
        val small = size.height < 100
        val w = (size.width - 14) * if (small) 1.1f / 2.1f else 1f
        val h = if (small) size.height - 14 else artHeight(size.height, 7f, reserved = 24f, share = .65f)
        val bitmap = surface(w, h, pixels, 360, 160)
        day.draw(bitmap)
        setImageViewBitmap(R.id.arc, bitmap)
        setTextViewText(R.id.rise, day.sunrise)
        setTextViewText(R.id.set, day.sunset)
        setTextViewText(R.id.next_event, if (configured == null) "Sample" else day.hint)
        setContentDescription(R.id.arc, day.nextLabel)
    }
}
