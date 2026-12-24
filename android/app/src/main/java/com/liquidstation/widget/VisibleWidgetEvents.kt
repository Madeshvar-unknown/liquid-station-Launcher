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
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import java.time.LocalDate

// Some implicit broadcasts only reach runtime receivers. Keep those scoped to visible wallpaper.
internal class VisibleWidgetEvents(private val service: Context) : BroadcastReceiver() {
    private var registered = false
    private var date: LocalDate? = null
    private var lastBattery: Triple<Int, Int, Int>? = null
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
        val calendar = placed(FlutedCalendarDotsWidget::class.java) || placed(FlutedSunTimesWidget::class.java)
        val controls = placed(FlutedControlCapsuleWidget::class.java)
        if (!battery && !calendar && !controls) return
        val filter = IntentFilter().apply {
            if (battery) {
                addAction(Intent.ACTION_BATTERY_CHANGED)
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
    }

    private fun refreshDate() {
        date = LocalDate.now()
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
                if (lastMuted == muted) return
                lastMuted = muted
                FlutedControlCapsuleWidget().refresh(context)
            }
            else -> {
                if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                    val state = Triple(
                        intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                        intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1),
                        intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)
                    )
                    if (lastBattery == state) return
                    lastBattery = state
                }
                FlutedBatteryAlarmWidget().refresh(context)
                FlutedHeroClockWidget().refresh(context)
            }
        }
    }
}
