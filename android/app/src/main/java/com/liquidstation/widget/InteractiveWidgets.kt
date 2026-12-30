package com.liquidstation.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import android.util.SizeF
import android.widget.RemoteViews
import com.liquidstation.LiquidGlassPrefs
import com.liquidstation.R
import java.time.LocalDate
import java.util.Locale
import kotlin.math.min

private class Focus(private val context: Context, private val id: Int) {
    private val prefs = LiquidGlassPrefs.preferences(context)
    private val key = "focus_${id}_"
    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    private var index = prefs.getInt(key + "preset", 0)
    val minutes get() = listOf(25, 50, 5)[index]
    val name get() = listOf("Focus", "Deep", "Break")[index]
    private val duration get() = minutes * 60000L
    val end = if (prefs.getInt(key + "boot", -2) == boot) prefs.getLong(key + "end", 0L) else 0L
    val left = if (end > 0) (end - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        else prefs.getLong(key + "left", duration)
    val running = end > 0 && left > 0

    private fun finishIntent() = PendingIntent.getBroadcast(context, id,
        Intent(context, WidgetTapReceiver::class.java).setAction(Tap.FINISH.name).putExtra("widget", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun clear() {
        context.getSystemService(AlarmManager::class.java).cancel(finishIntent())
        prefs.edit().remove(key + "preset").remove(key + "end").remove(key + "boot").remove(key + "left").apply()
    }

    fun act(action: String?) {
        if (action == Tap.FINISH.name && running) return
        val alarms = context.getSystemService(AlarmManager::class.java)
        val finish = finishIntent()
        alarms.cancel(finish)
        if (action == Tap.PRESET.name) index = (index + 1) % 3
        val remaining = when (action) {
            Tap.TIMER.name -> if (left == 0L) duration else left
            Tap.FINISH.name -> 0L
            else -> duration
        }
        val deadline = if (action == Tap.TIMER.name && !running) SystemClock.elapsedRealtime() + remaining else 0L
        prefs.edit().putInt(key + "preset", index).putInt(key + "boot", boot)
            .putLong(key + "end", deadline).putLong(key + "left", remaining).apply()
        // One silent, non-waking completion. Seconds are rendered entirely by the host.
        if (deadline != 0L) alarms.set(AlarmManager.ELAPSED_REALTIME, deadline, finish)
    }
}

class LiquidFocusTimerWidget : StationWidget(R.layout.widget_focus) {
    internal fun action(context: Context, id: Int, action: String?) {
        Focus(context, id).act(action)
        refresh(context)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        super.onDeleted(context, ids)
        ids.forEach { Focus(context, it).clear() }
    }

    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        bind(context, id, R.id.widget_root, Tap.CLOCK)
        val focus = Focus(context, id)
        bind(context, id, R.id.toggle, Tap.TIMER)
        bind(context, id, R.id.reset, Tap.RESET)
        bind(context, id, R.id.preset, Tap.PRESET)
        setTextViewText(R.id.preset, if (size.height > 95) "${focus.name} ${focus.minutes}m" else "${focus.minutes}m")
        setTextViewText(R.id.toggle, if (focus.running) "Pause" else "Start")
        setInt(R.id.toggle, "setBackgroundResource", if (focus.running) R.drawable.focus_active else R.drawable.focus_ready)
        show(R.id.timer, focus.running)
        show(R.id.paused, !focus.running)
        setChronometerCountDown(R.id.timer, true)
        setChronometer(R.id.timer, focus.end, null, focus.running)
        val seconds = (focus.left + 999) / 1000
        setTextViewText(R.id.paused, String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60))
    }
}

class LiquidStreakHeatmapWidget : StationWidget(R.layout.widget_streak) {
    internal fun checkIn(context: Context) {
        val prefs = LiquidGlassPrefs.preferences(context)
        val today = LocalDate.now().toEpochDay()
        val days = prefs.getStringSet("days", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }
            .filter { it >= today - 29 }.map { it.toString() }.toMutableSet()
        val last = prefs.getLong("last_day", -1)
        if (days.add(today.toString())) {
            val count = if (last == today - 1) prefs.getInt("run", 0) + 1 else 1
            prefs.edit().putStringSet("days", days).putLong("last_day", today).putInt("run", count).apply()
        }
        refresh(context)
    }

    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        bind(context, id, R.id.widget_root, Tap.CHECK_IN)
        val prefs = LiquidGlassPrefs.preferences(context)
        val days = prefs.getStringSet("days", emptySet()).orEmpty()
        val today = LocalDate.now().toEpochDay()
        val count = if (today - prefs.getLong("last_day", -1) in 0L..1L) prefs.getInt("run", 0) else 0
        setTextViewText(R.id.habit, prefs.getString("habit", "Focus"))
        setTextViewText(R.id.streak, if (count == 1) "1 day" else "$count days")
        val bitmap = surface(size.width - 18, artHeight(size.height, 9f), pixels)
        val c = Canvas(bitmap)
        val p = ink(context)
        val cols = if (size.width > size.height * 1.55f) 10 else 6
        val dx = bitmap.width.toFloat() / cols
        val dy = bitmap.height.toFloat() / (30 / cols)
        val r = min(dx, dy) * .28f
        repeat(30) {
            val checked = (today - 29 + it).toString() in days
            p.color = when {
                it == 29 -> if (checked) AQUA else 0xFFFF8FA3.toInt()
                checked -> AQUA
                else -> 0x50FFFFFF
            }
            if (it == 29) p.setShadowLayer(r * .8f, 0f, 0f, p.color)
            c.drawCircle((it % cols + .5f) * dx, (it / cols + .5f) * dy, r, p)
        }
        setImageViewBitmap(R.id.matrix, bitmap)
    }
}

class LiquidMediaBarWidget : StationWidget(R.layout.widget_media) {
    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        bind(context, id, R.id.widget_root, Tap.MUSIC)
        bind(context, id, R.id.lower, Tap.LOWER)
        bind(context, id, R.id.raise, Tap.RAISE)
        bind(context, id, R.id.mute, Tap.MEDIA_MUTE)
        val audio = context.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
        val level = audio.getStreamVolume(stream)
        setImageViewResource(R.id.mute, if (audio.isStreamMute(stream)) R.drawable.ic_media_muted else R.drawable.ic_media)
        val extra = if (android.os.Build.VERSION.SDK_INT >= 31) {
            val grow = ((size.width - 144f) / 5f).coerceIn(0f, 22f)
            val dp = android.util.TypedValue.COMPLEX_UNIT_DIP
            setViewLayoutWidth(R.id.lower, 22f + grow, dp)
            setViewLayoutWidth(R.id.raise, 22f + grow, dp)
            setViewLayoutWidth(R.id.mute, 20f + grow, dp)
            grow * 3
        } else 0f
        val width = (size.width - 88 - extra).coerceAtLeast(8f)
        val bitmap = surface(width, min(12f, width / 4), pixels, 280, 24)
        val c = Canvas(bitmap)
        val p = ink(context)
        val steps = min(max, (width / 4).toInt().coerceAtLeast(4))
        val step = bitmap.width.toFloat() / steps
        repeat(steps) {
            p.color = if (it * max < level * steps) AQUA else 0x48FFFFFF
            c.drawRoundRect(it * step, 0f, (it + .75f) * step, bitmap.height.toFloat(), step / 3, step / 3, p)
        }
        setImageViewBitmap(R.id.volume, bitmap)
        setContentDescription(R.id.volume, "Media volume $level of $max")
    }
}
