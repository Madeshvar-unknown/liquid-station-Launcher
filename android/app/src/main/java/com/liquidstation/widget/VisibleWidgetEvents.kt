package com.liquidstation.widget

import android.app.AlarmManager
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat
import java.time.LocalDate

// Some implicit broadcasts only reach runtime receivers. Keep those scoped to visible wallpaper.
internal class VisibleWidgetEvents(private val service: Context) : BroadcastReceiver() {
    private var registered = false
    private var date: LocalDate? = null
    private var lastMuted: Boolean? = null

    fun setVisible(active: Boolean) {
        if (active == registered) return
        if (!active) {
            service.unregisterReceiver(this)
            registered = false
            return
        }
        val manager = AppWidgetManager.getInstance(service)
        fun placed(provider: Class<out StationWidget>) =
            manager.getAppWidgetIds(ComponentName(service, provider)).isNotEmpty()
        val battery = placed(FlutedBatteryAlarmWidget::class.java) || placed(FlutedHeroClockWidget::class.java)
        val calendar = placed(LiquidWeekWidget::class.java) || placed(LiquidMatrixDateWidget::class.java) || placed(LiquidLunaWidget::class.java) ||
            placed(LiquidWaterWidget::class.java) || placed(FlutedCalendarDotsWidget::class.java) || placed(FlutedSunTimesWidget::class.java) ||
            placed(LiquidStreakHeatmapWidget::class.java) || placed(FlutedHeroClockWidget::class.java)
        val controls = placed(FlutedControlCapsuleWidget::class.java) || placed(LiquidMediaBarWidget::class.java)
        if (!battery && !calendar && !controls) return
        val filter = IntentFilter().apply {
            if (battery) {
                addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            }
            if (calendar) addAction(Intent.ACTION_DATE_CHANGED)
            if (controls) {
                addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
                addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
                addAction("android.media.VOLUME_CHANGED_ACTION")
            }
        }
        registered = true
        ContextCompat.registerReceiver(service, this, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (calendar && date != LocalDate.now()) refreshDate()
        else if (calendar) FlutedSunTimesWidget().refresh(service)
        if (controls) LiquidMediaBarWidget().refresh(service)
    }

    private fun refreshDate() {
        date = LocalDate.now()
        LiquidWeekWidget().refresh(service)
        LiquidMatrixDateWidget().refresh(service)
        LiquidLunaWidget().refresh(service)
        LiquidWaterWidget().refresh(service)
        LiquidStreakHeatmapWidget().refresh(service)
        FlutedHeroClockWidget().refresh(service)
        FlutedCalendarDotsWidget().refresh(service)
        FlutedSunTimesWidget().refresh(service)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_DATE_CHANGED -> refreshDate()
            AudioManager.RINGER_MODE_CHANGED_ACTION,
            NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> FlutedControlCapsuleWidget().refresh(context)
            "android.media.VOLUME_CHANGED_ACTION" -> {
                val muted = try {
                    context.getSystemService(AudioManager::class.java).isStreamMute(AudioManager.STREAM_MUSIC)
                } catch (_: Exception) {
                    return
                }
                LiquidMediaBarWidget().refresh(context)
                if (lastMuted == muted) return
                lastMuted = muted
                FlutedControlCapsuleWidget().refresh(context)
            }
            else -> {
                FlutedBatteryAlarmWidget().refresh(context)
                FlutedHeroClockWidget().refresh(context)
            }
        }
    }
}
