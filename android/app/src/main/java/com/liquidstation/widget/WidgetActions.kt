package com.liquidstation.widget

import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.*
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.widget.RemoteViews
import android.widget.Toast
import com.liquidstation.LiquidGlassPrefs
import com.liquidstation.LiquidRippleBus
import com.liquidstation.MainLauncherActivity
import com.liquidstation.R

internal enum class Tap(val broadcast: Boolean = false) {
    MADDY_OPEN, MADDY_CYCLE(true), MADDY_SLEEP(true),
    CLOCK, MUSIC, WEATHER, STORAGE, NOTES, EDIT_NOTE, STORY, FILES, RECORDER, CALCULATOR, SETTINGS,
    NEWS_REFRESH(true), NEWS_NEXT(true),
    ALARMS, BATTERY, CALENDAR, STUDIO, WIFI, BLUETOOTH, ACCESS, WRITE_SETTINGS,
    CALENDAR_MODE(true), REFRESH(true), SUN(true), TORCH(true), SOUND(true), DND(true),
    MEDIA_MUTE(true), ROTATE(true), LOWER(true), RAISE(true), CHECK_IN(true),
    TIMER(true), PRESET(true), RESET(true), FINISH(true), CALIBRATE(true),
    FACE(true), LEFT(true), RIGHT(true)
}

internal fun RemoteViews.bind(context: Context, id: Int, view: Int, tap: Tap) {
    if (id == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID) return
    val target = when {
        tap.broadcast -> WidgetTapReceiver::class.java
        tap == Tap.EDIT_NOTE -> NoteActivity::class.java
        else -> WidgetActionActivity::class.java
    }
    val intent = Intent(context, target).setAction(tap.name).putExtra("widget", id)
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    setOnClickPendingIntent(
        view,
        if (tap.broadcast) PendingIntent.getBroadcast(context, id, intent, flags)
        else PendingIntent.getActivity(context, id, intent, flags)
    )
}

private fun Context.ripple(intent: Intent) {
    val bounds = intent.sourceBounds
    val screen = resources.displayMetrics
    LiquidRippleBus.emit(
        bounds?.exactCenterX()?.div(screen.widthPixels) ?: .5f,
        bounds?.exactCenterY()?.div(screen.heightPixels) ?: .4f
    )
}

private fun Context.unavailable() =
    Toast.makeText(this, "Unavailable on this device", Toast.LENGTH_SHORT).show()

// Activity PendingIntents keep navigation user-initiated under background launch limits.
class WidgetActionActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        ripple(intent)
        // Resolve only app destinations, never initialize the launcher's app/icon cache.
        fun apps(vararg names: String) = names.mapNotNull { packageManager.getLaunchIntentForPackage(it) }
        val clock by lazy { apps("com.coloros.alarmclock", "com.oplus.alarmclock", "com.google.android.deskclock", "com.android.deskclock") }
        val options = when (intent.action) {
            Tap.MADDY_OPEN.name -> {
                val pkg = LiquidGlassPrefs.preferences(this).getString(Maddy.PACKAGE, "").orEmpty().trim()
                val launch = if (pkg.isEmpty()) null else packageManager.getLaunchIntentForPackage(pkg)
                listOfNotNull(launch, Intent(this, MainLauncherActivity::class.java))
            }
            Tap.CLOCK.name -> clock + Intent(AlarmClock.ACTION_SHOW_ALARMS)
            Tap.MUSIC.name -> listOf(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)) +
                apps("com.meld.app", "com.google.android.apps.youtube.music", "com.spotify.music", "com.heytap.music", "com.oppo.music")
            Tap.WEATHER.name -> apps("com.coloros.weather2", "com.oplus.weather", "com.heytap.weather",
                "com.google.android.apps.weather") + Intent(this, MainLauncherActivity::class.java)
            Tap.STORAGE.name -> listOf(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            Tap.CALCULATOR.name -> listOf(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)) +
                apps("com.coloros.calculator", "com.google.android.calculator", "com.android.calculator2")
            Tap.RECORDER.name -> apps("com.coloros.soundrecorder", "com.oplus.soundrecorder",
                "com.google.android.apps.recorder", "com.android.soundrecorder") +
                Intent(android.provider.MediaStore.Audio.Media.RECORD_SOUND_ACTION)
            Tap.FILES.name -> apps("com.coloros.filemanager", "com.oplus.filemanager", "com.google.android.apps.nbu.files",
                "com.google.android.documentsui") + Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            Tap.SETTINGS.name -> listOf(Intent(Settings.ACTION_SETTINGS))
            Tap.NOTES.name -> apps("com.coloros.note", "com.oplus.note", "com.coloros.notes", "com.google.android.keep") +
                Intent(this, NoteActivity::class.java)
            Tap.STORY.name -> listOf(Intent(Intent.ACTION_VIEW, Headlines.link(this)))

            Tap.ALARMS.name -> listOf(Intent(AlarmClock.ACTION_SHOW_ALARMS)) + clock
            Tap.BATTERY.name -> listOf(Intent(Intent.ACTION_POWER_USAGE_SUMMARY), Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
            Tap.WIFI.name -> listOf(Intent(Settings.Panel.ACTION_WIFI), Intent(Settings.ACTION_WIFI_SETTINGS))
            Tap.BLUETOOTH.name -> listOf(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            Tap.ACCESS.name -> listOf(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            Tap.WRITE_SETTINGS.name -> listOf(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")),
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)
            )
            Tap.CALENDAR.name -> listOf(
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR),
                Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
                    .appendPath(System.currentTimeMillis().toString()).build())
            ) + apps("com.oplus.calendar", "com.google.android.calendar", "com.android.calendar", "com.coloros.calendar")
            else -> listOf(Intent(this, MainLauncherActivity::class.java))
        }
        val opened = options.any {
            try {
                startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }
        if (!opened) unavailable()
        finish()
    }
}

internal enum class Slot3(val label: String) {
    DND("DND"),
    WIFI("Wi-Fi Sheet")
}

internal enum class Slot(val label: String) {
    MEDIA("Media Mute"),
    ROTATE("Auto-Rotate"),
    WIFI("Wi-Fi Sheet"),
    BLUETOOTH("Bluetooth")
}

internal fun slot3(context: Context) = Slot3.entries.firstOrNull {
    it.name == LiquidGlassPrefs.preferences(context).getString("slot3", null)
} ?: Slot3.DND

internal fun slot(context: Context) = Slot.entries.firstOrNull {
    it.name == LiquidGlassPrefs.preferences(context).getString("slot4", null)
} ?: Slot.MEDIA

class FlutedControlCapsuleWidget : StationWidget(R.layout.widget_controls) {
    override fun layoutFor(size: android.util.SizeF) =
        if (size.height < 108) R.layout.widget_controls_bar else R.layout.widget_controls

    override fun RemoteViews.render(context: Context, id: Int, size: android.util.SizeF, pixels: Int) {
        val prefs = LiquidGlassPrefs.preferences(context)
        val notifications = context.getSystemService(NotificationManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)

        // A narrow single row has space for symbols only. Preserve the action names for TalkBack.
        val symbolsOnly = size.height < 108 && (size.width < 190 || size.height < 58)
        for (label in intArrayOf(R.id.torch, R.id.sound, R.id.slot3, R.id.slot)) show(label, !symbolsOnly)
        setContentDescription(R.id.torch_tile, "Torch")
        setContentDescription(R.id.sound_tile, "Sound mode")
        setContentDescription(R.id.slot3_tile, slot3(context).label)
        setContentDescription(R.id.slot_tile, slot(context).label)

        // Slot 1: Torch (real 1-tap toggle)
        bind(context, id, R.id.torch_tile, Tap.TORCH)
        val lit = prefs.getBoolean("torch", false)
        setInt(R.id.torch_tile, "setBackgroundResource", if (lit) R.drawable.bg_well_amber else R.drawable.bg_well_idle)
        setImageViewResource(R.id.torch_dot, if (lit) R.drawable.widget_dot_amber else R.drawable.widget_dot_inactive)

        // Slot 2: Sound (NORMAL -> VIBRATE -> SILENT when DND policy access is granted)
        bind(context, id, R.id.sound_tile, Tap.SOUND)
        val (soundText, soundIcon, soundDot, soundWell) = when (audio.ringerMode) {
            AudioManager.RINGER_MODE_VIBRATE -> Quad("Vibrate", R.drawable.widget_sound_vibrate, R.drawable.widget_dot_amber, R.drawable.bg_well_vibrate)
            AudioManager.RINGER_MODE_SILENT -> Quad("Mute", R.drawable.widget_sound_mute, R.drawable.widget_dot_rose, R.drawable.bg_well_coral)
            else -> Quad("Sound", R.drawable.widget_sound_normal, R.drawable.widget_dot_aqua, R.drawable.bg_well_aqua)
        }
        setTextViewText(R.id.sound, soundText)
        setImageViewResource(R.id.sound_icon, soundIcon)
        setImageViewResource(R.id.sound_dot, soundDot)
        setInt(R.id.sound_tile, "setBackgroundResource", soundWell)

        // Slot 3: DND (default real 1-tap toggle) or Wi-Fi Sheet
        when (slot3(context)) {
            Slot3.DND -> {
                val granted = notifications.isNotificationPolicyAccessGranted
                val quiet = notifications.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
                bind(context, id, R.id.slot3_tile, if (granted) Tap.DND else Tap.ACCESS)
                setTextViewText(R.id.slot3, if (quiet) "DND On" else "DND")
                setImageViewResource(R.id.slot3_icon, R.drawable.ic_dnd)
                setImageViewResource(R.id.slot3_dot, if (quiet) R.drawable.widget_dot_rose else R.drawable.widget_dot_inactive)
                setInt(R.id.slot3_tile, "setBackgroundResource", if (quiet) R.drawable.bg_well_coral else R.drawable.bg_well_idle)
            }
            Slot3.WIFI -> {
                bind(context, id, R.id.slot3_tile, Tap.WIFI)
                setTextViewText(R.id.slot3, "Wi-Fi")
                setImageViewResource(R.id.slot3_icon, R.drawable.ic_internet)
                setImageViewResource(R.id.slot3_dot, R.drawable.widget_dot_aqua)
                setInt(R.id.slot3_tile, "setBackgroundResource", R.drawable.bg_well_aqua)
            }
        }

        // Slot 4: Media Mute (default real 1-tap toggle), Auto-Rotate, Wi-Fi Sheet, or Bluetooth
        when (slot(context)) {
            Slot.MEDIA -> {
                val muted = try {
                    audio.isStreamMute(AudioManager.STREAM_MUSIC)
                } catch (_: Exception) {
                    false
                }
                bind(context, id, R.id.slot_tile, Tap.MEDIA_MUTE)
                setTextViewText(R.id.slot, if (muted) "Muted" else "Media")
                setImageViewResource(R.id.slot_icon, if (muted) R.drawable.ic_media_muted else R.drawable.ic_media)
                setImageViewResource(R.id.slot_dot, if (muted) R.drawable.widget_dot_rose else R.drawable.widget_dot_aqua)
                setInt(R.id.slot_tile, "setBackgroundResource", if (muted) R.drawable.bg_well_coral else R.drawable.bg_well_aqua)
            }
            Slot.ROTATE -> {
                val canWrite = Settings.System.canWrite(context)
                val autoRotate = try {
                    Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
                } catch (_: Exception) {
                    false
                }
                bind(context, id, R.id.slot_tile, if (canWrite) Tap.ROTATE else Tap.WRITE_SETTINGS)
                setTextViewText(R.id.slot, if (autoRotate) "Rotate" else "Locked")
                setImageViewResource(R.id.slot_icon, R.drawable.ic_rotate)
                setImageViewResource(R.id.slot_dot, if (autoRotate) R.drawable.widget_dot_aqua else R.drawable.widget_dot_inactive)
                setInt(R.id.slot_tile, "setBackgroundResource", if (autoRotate) R.drawable.bg_well_aqua else R.drawable.bg_well_idle)
            }
            Slot.WIFI -> {
                bind(context, id, R.id.slot_tile, Tap.WIFI)
                setTextViewText(R.id.slot, "Wi-Fi")
                setImageViewResource(R.id.slot_icon, R.drawable.ic_internet)
                setImageViewResource(R.id.slot_dot, R.drawable.widget_dot_aqua)
                setInt(R.id.slot_tile, "setBackgroundResource", R.drawable.bg_well_aqua)
            }
            Slot.BLUETOOTH -> {
                bind(context, id, R.id.slot_tile, Tap.BLUETOOTH)
                setTextViewText(R.id.slot, "Bluetooth")
                setImageViewResource(R.id.slot_icon, R.drawable.ic_bluetooth)
                setImageViewResource(R.id.slot_dot, R.drawable.widget_dot_aqua)
                setInt(R.id.slot_tile, "setBackgroundResource", R.drawable.bg_well_aqua)
            }
        }
    }
}

private data class Quad(val text: String, val icon: Int, val dot: Int, val well: Int)

class WidgetTapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("widget", 0)
        if (intent.action != Tap.FINISH.name) context.ripple(intent)
        val prefs = LiquidGlassPrefs.preferences(context)
        val notifications = context.getSystemService(NotificationManager::class.java)
        when (intent.action) {
            Tap.MADDY_CYCLE.name -> Maddy.set(context, Pose.entries[(Maddy.pose(context).ordinal + 1) % Pose.entries.size])
            Tap.MADDY_SLEEP.name -> Maddy.set(context, Pose.IDLE)
            Tap.NEWS_NEXT.name -> Headlines.next(context)
            Tap.NEWS_REFRESH.name -> Headlines.fetch(context, goAsync())
            Tap.FACE.name, Tap.LEFT.name, Tap.RIGHT.name ->
                collectionTap(context, id, Tap.valueOf(intent.action!!))
            Tap.CALIBRATE.name -> {
                Toast.makeText(context, LiquidGlassPrefs.capture(context, id, intent.sourceBounds), Toast.LENGTH_SHORT).show()
                refreshWidgets(context)
            }
            Tap.TIMER.name, Tap.RESET.name, Tap.PRESET.name, Tap.FINISH.name ->
                LiquidFocusTimerWidget().action(context, id, intent.action)
            Tap.CHECK_IN.name -> LiquidStreakHeatmapWidget().checkIn(context)
            Tap.CALENDAR_MODE.name -> {
                val key = "year_${intent.getIntExtra("widget", 0)}"
                prefs.edit().putBoolean(key, !prefs.getBoolean(key, false)).apply()
                FlutedCalendarDotsWidget().refresh(context)
            }
            Tap.REFRESH.name -> {
                FlutedBatteryAlarmWidget().refresh(context)
                FlutedHeroClockWidget().refresh(context)
            }
            Tap.SUN.name -> FlutedSunTimesWidget().refresh(context)
            else -> {
                try {
                    when (intent.action) {
                        Tap.TORCH.name -> toggleTorch(context, prefs)
                        Tap.SOUND.name -> {
                            val audio = context.getSystemService(AudioManager::class.java)
                            val access = notifications.isNotificationPolicyAccessGranted
                            val mode = audio.ringerMode
                            if (access || mode != AudioManager.RINGER_MODE_SILENT) {
                                audio.ringerMode = when (mode) {
                                    AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
                                    AudioManager.RINGER_MODE_VIBRATE -> if (access) AudioManager.RINGER_MODE_SILENT
                                        else AudioManager.RINGER_MODE_NORMAL
                                    else -> AudioManager.RINGER_MODE_NORMAL
                                }
                            } else context.unavailable()
                        }
                        Tap.DND.name -> if (notifications.isNotificationPolicyAccessGranted) {
                            val all = NotificationManager.INTERRUPTION_FILTER_ALL
                            notifications.setInterruptionFilter(
                                if (notifications.currentInterruptionFilter == all)
                                    NotificationManager.INTERRUPTION_FILTER_PRIORITY else all
                            )
                        }
                        Tap.MEDIA_MUTE.name, Tap.LOWER.name, Tap.RAISE.name -> {
                            val audio = context.getSystemService(AudioManager::class.java)
                            val direction = when (intent.action) {
                                Tap.LOWER.name -> AudioManager.ADJUST_LOWER
                                Tap.RAISE.name -> AudioManager.ADJUST_RAISE
                                else -> AudioManager.ADJUST_TOGGLE_MUTE
                            }
                            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
                            LiquidMediaBarWidget().refresh(context)
                        }
                        Tap.ROTATE.name -> if (Settings.System.canWrite(context)) {
                            val resolver = context.contentResolver
                            val current = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 0)
                            Settings.System.putInt(
                                resolver,
                                Settings.System.ACCELEROMETER_ROTATION,
                                if (current == 1) 0 else 1
                            )
                        }
                    }
                } catch (_: SecurityException) {
                    context.unavailable()
                } catch (_: CameraAccessException) {
                    context.unavailable()
                } catch (_: IllegalArgumentException) {
                    context.unavailable()
                }
                FlutedControlCapsuleWidget().refresh(context)
            }
        }
    }

    private fun toggleTorch(context: Context, prefs: SharedPreferences) {
        val cameras = context.getSystemService(CameraManager::class.java)
        val rear = cameras.cameraIdList.firstOrNull {
            val info = cameras.getCameraCharacteristics(it)
            info[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK &&
                info[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true
        } ?: return context.unavailable()
        val next = !prefs.getBoolean("torch", false)
        cameras.setTorchMode(rear, next)
        prefs.edit().putBoolean("torch", next).apply()
    }
}
