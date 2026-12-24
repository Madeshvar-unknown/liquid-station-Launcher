package com.liquidstation.widget

import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.AudioManager
import android.widget.RemoteViews
import com.liquidstation.LiquidGlassPrefs
import com.liquidstation.LiquidRippleBus
import com.liquidstation.R
import java.time.LocalDateTime
import kotlin.math.roundToInt

abstract class LiquidWidgetProvider(private val slot: Int, private val layout: Int) : AppWidgetProvider() {
    private fun ids(context: Context): IntArray = AppWidgetManager.getInstance(context)
        .getAppWidgetIds(ComponentName(context, javaClass))

    final override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val manager = AppWidgetManager.getInstance(context)
        when (intent.action) {
            TAP -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val widgets = ids(context)
                if (id !in widgets) return
                intent.sourceBounds?.let { LiquidGlassPrefs.updateRectFromSourceBounds(context, slot, it) }
                val rect = LiquidGlassPrefs.glassRect(context, slot).split(',').mapNotNull(String::toFloatOrNull)
                if (rect.size == 4) {
                    LiquidRippleBus.emit((rect[0] + rect[2]) / 2, (rect[1] + rect[3]) / 2)
                }
                onTap(context, id)
                onUpdate(context, manager, if (slot == 2) widgets else intArrayOf(id))
            }
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                if (slot == 1) onUpdate(context, manager, ids(context))
            }
        }
    }

    final override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            val views = RemoteViews(context.packageName, layout)
            val tap = Intent(context, javaClass).setAction(TAP)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getBroadcast(
                context, id, tap, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ))
            render(context, id, views)
            manager.updateAppWidget(id, views)
        }
    }

    protected open fun onTap(context: Context, id: Int) = Unit
    protected open fun render(context: Context, id: Int, views: RemoteViews) = Unit

    private companion object {
        const val TAP = "com.liquidstation.action.WIDGET_TAP"
    }
}

class LiquidClockWidgetProvider : LiquidWidgetProvider(0, R.layout.liquid_clock_widget)

class LiquidDotMatrixWidgetProvider : LiquidWidgetProvider(1, R.layout.liquid_dot_matrix_widget) {
    private fun modeKey(id: Int) = "dot_matrix_mode_$id"
    private fun mode(context: Context, id: Int): Int =
        LiquidGlassPrefs.preferences(context).getInt(modeKey(id), 0).coerceIn(0, 2)

    override fun onTap(context: Context, id: Int) {
        LiquidGlassPrefs.preferences(context).edit().putInt(modeKey(id), (mode(context, id) + 1) % 3).apply()
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val edit = LiquidGlassPrefs.preferences(context).edit()
        appWidgetIds.forEach { edit.remove(modeKey(it)) }
        edit.apply()
    }

    override fun render(context: Context, id: Int, views: RemoteViews) {
        val now = LocalDateTime.now()
        val date = now.toLocalDate()
        val dayProgress = now.toLocalTime().toSecondOfDay() / 86400f
        val (label, caption, progress) = when (mode(context, id)) {
            1 -> Triple("MONTH", "D${date.dayOfMonth} / ${date.lengthOfMonth()}",
                (date.dayOfMonth - 1 + dayProgress) / date.lengthOfMonth())
            2 -> Triple("DAY", "H${now.hour.toString().padStart(2, '0')} / 24", dayProgress)
            else -> Triple("YEAR", "D${date.dayOfYear} / ${date.lengthOfYear()}",
                (date.dayOfYear - 1 + dayProgress) / date.lengthOfYear())
        }
        views.setTextViewText(R.id.dot_label, label)
        views.setTextViewText(R.id.dot_percentage, "${(progress * 100).roundToInt()}%")
        views.setTextViewText(R.id.dot_caption, caption)
        views.setImageViewBitmap(R.id.dot_image, drawDots(progress))
    }

    private fun drawDots(progress: Float): Bitmap {
        val bitmap = Bitmap.createBitmap(320, 220, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cell = 25f
        val active = (progress * 72).toInt().coerceIn(0, 71)
        for (index in 0 until 72) {
            val x = 160f + (index % 12 - 5.5f) * cell
            val y = 110f + (index / 12 - 2.5f) * cell
            if (index == active) {
                paint.color = 0x388CE6FF
                canvas.drawCircle(x, y, cell * 0.48f, paint)
            }
            paint.color = when {
                index < active -> 0xFFEAF6FF.toInt()
                index == active -> 0xFF8CE6FF.toInt()
                else -> 0x26FFFFFF
            }
            canvas.drawCircle(x, y, cell * 0.30f, paint)
        }
        return bitmap
    }
}

class LiquidSoundWidgetProvider : LiquidWidgetProvider(2, R.layout.liquid_sound_widget) {
    override fun onTap(context: Context, id: Int) {
        val audio = context.getSystemService(AudioManager::class.java)
        val access = context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        val current = audio.ringerMode
        // Android can block leaving Silent as well as entering it when crossing a DND boundary.
        if (!access && current == AudioManager.RINGER_MODE_SILENT) return
        val next = when (current) {
            AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
            AudioManager.RINGER_MODE_VIBRATE ->
                if (access) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        try {
            audio.ringerMode = next
        } catch (_: SecurityException) {
            // Permission or DND state may change between the check and the request.
        }
    }

    override fun render(context: Context, id: Int, views: RemoteViews) {
        val access = context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        val state = when (context.getSystemService(AudioManager::class.java).ringerMode) {
            AudioManager.RINGER_MODE_VIBRATE -> SoundState.VIBRATE
            AudioManager.RINGER_MODE_SILENT -> SoundState.MUTE
            else -> SoundState.SOUND
        }
        views.setTextViewText(R.id.sound_title, state.title)
        views.setTextViewText(R.id.sound_subtitle, if (access) state.subtitle else "DND off")
        views.setImageViewResource(R.id.sound_icon, state.icon)
        val dots = intArrayOf(R.id.sound_step_one, R.id.sound_step_two, R.id.sound_step_three)
        dots.forEachIndexed { index, view ->
            views.setImageViewResource(view, if (index == state.ordinal) state.dot else R.drawable.widget_dot_inactive)
        }
    }

    private enum class SoundState(val title: String, val subtitle: String, val icon: Int, val dot: Int) {
        SOUND("Sound", "Ring active", R.drawable.widget_sound_normal, R.drawable.widget_dot_aqua),
        VIBRATE("Vibrate", "Haptic only", R.drawable.widget_sound_vibrate, R.drawable.widget_dot_amber),
        MUTE("Mute", "Silent", R.drawable.widget_sound_mute, R.drawable.widget_dot_rose)
    }
}
