package com.liquidstation.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import com.liquidstation.LiquidGlassPrefs
import com.liquidstation.R

internal enum class Pose(val compact: Int, val wide: Int, val title: String, val headline: String) {
    IDLE(R.layout.widget_maddy_idle_compact, R.layout.widget_maddy_idle_wide, "Sleeping", "Resting · Zzz"),
    LISTENING(R.layout.widget_maddy_listen_compact, R.layout.widget_maddy_listen_wide, "Listening", "Listening..."),
    WORKING(R.layout.widget_maddy_jump_compact, R.layout.widget_maddy_jump_wide, "Working", "On it!");

    companion object {
        fun parse(value: String?) = when (value?.trim()?.lowercase()) {
            "idle", "sleep", "sleeping", "done" -> IDLE
            "listening", "wake", "waking" -> LISTENING
            "thinking", "working", "jumping", "playing", "speaking" -> WORKING
            else -> null
        }
    }
}

internal object Maddy {
    const val ACTION = "com.liquidstation.action.MADDY_STATE"
    const val STATE = "maddy_state"
    const val LABEL = "maddy_label"
    const val PACKAGE = "maddy_package"
    private val controls = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]")

    fun pose(context: Context) = Pose.parse(LiquidGlassPrefs.preferences(context).getString(STATE, null)) ?: Pose.IDLE

    fun set(context: Context, pose: Pose, label: String? = null) {
        val clean = label.orEmpty().replace(controls, "").trim().take(24)
            .dropLastWhile { it.isHighSurrogate() }.trimEnd()
        val prefs = LiquidGlassPrefs.preferences(context)
        if (prefs.getString(STATE, null) == pose.name && prefs.getString(LABEL, null) == clean) return
        prefs.edit().putString(STATE, pose.name).putString(LABEL, clean).apply()
        refresh(context)
    }

    fun refresh(context: Context, requested: IntArray? = null) {
        val manager = AppWidgetManager.getInstance(context)
        val owner = ComponentName(context, MaddyBotWidgetProvider::class.java)
        for (id in manager.getAppWidgetIds(owner)) {
            if (requested != null && id !in requested) continue
            val options = manager.getAppWidgetOptions(id)
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            val fallback = SizeF(width.takeIf { it > 0 }?.toFloat() ?: 140f,
                height.takeIf { it > 0 }?.toFloat() ?: 140f)
            val views = if (Build.VERSION.SDK_INT >= 31) {
                @Suppress("DEPRECATION")
                val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                    .orEmpty().filter { it.width > 0 && it.height > 0 }.distinct().take(16)
                val variants = sizes.ifEmpty {
                    listOf(SizeF(110f, 110f), SizeF(180f, 110f), SizeF(180f, 180f), SizeF(250f, 110f), fallback)
                }
                RemoteViews(variants.associateWith { render(context, id, it) })
            } else render(context, id, fallback)
            manager.updateAppWidget(id, views)
        }
    }

    fun render(context: Context, id: Int, size: SizeF): RemoteViews {
        val prefs = LiquidGlassPrefs.preferences(context)
        val pose = pose(context)
        // The wide panel needs room for its title, status and action row.
        val wide = size.width >= 175 && size.height >= 88 && size.width >= 1.23f * size.height
        val label = prefs.getString(LABEL, null).orEmpty()
        return RemoteViews(context.packageName, if (wide) pose.wide else pose.compact).apply {
            val shell = when (prefs.getString("glass_style", "crystal")) {
                "sakura" -> R.drawable.glass_sakura
                "smoked" -> R.drawable.glass_smoked
                else -> R.drawable.glass_crystal
            }
            setInt(R.id.maddy_root, "setBackgroundResource", shell)
            setTextViewText(R.id.maddy_status, if (wide) pose.title else label.ifEmpty { pose.title })
            bind(context, id, R.id.maddy_root, Tap.MADDY_CYCLE)
            if (wide) {
                setTextViewText(R.id.maddy_headline, label.ifEmpty { pose.headline })
                bind(context, id, R.id.maddy_toggle, if (pose == Pose.IDLE) Tap.MADDY_CYCLE else Tap.MADDY_SLEEP)
                bind(context, id, R.id.maddy_open, Tap.MADDY_OPEN)
            }
        }
    }
}

class MaddyBotWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Maddy.ACTION -> {
                // The public contract accepts display data only. Ignore ripple and all navigation extras.
                val pose = Pose.parse(intent.getStringExtra("state")) ?: return
                Maddy.set(context, pose, intent.getStringExtra("label"))
                if (isOrderedBroadcast) resultData = pose.name
            }
            AppWidgetManager.ACTION_APPWIDGET_UPDATE,
            AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        Maddy.refresh(context, ids)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        Maddy.refresh(context, intArrayOf(id))
}
