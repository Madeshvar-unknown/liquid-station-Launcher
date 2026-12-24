package com.liquidstation

import android.app.WallpaperManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.liquidstation.launcher.AppIconCache
import com.liquidstation.launcher.AppRepository
import com.liquidstation.launcher.LauncherScreen
import com.liquidstation.launcher.LiquidLauncherTheme
import com.liquidstation.launcher.PAGE_COUNT
import java.util.concurrent.Executors

class MainLauncherActivity : ComponentActivity() {
    private var wallpaperActive by mutableStateOf(false)
    private var isHomeLaunch by mutableStateOf(false)
    private var launcherEnabled by mutableStateOf(false)
    private var needsDndAccess by mutableStateOf(false)
    private var lastScrollOffset = 0f
    private val wallpaperExecutor = Executors.newSingleThreadExecutor()
    private val powerManager by lazy { getSystemService(PowerManager::class.java) }
    private var ambientWatching = false
    private val powerSaveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            AmbientRateSignal.updatePowerSaveMode(powerManager.isPowerSaveMode)
        }
    }
    private val thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
        AmbientRateSignal.updateThermalRestricted(status >= PowerManager.THERMAL_STATUS_MODERATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d("ExitTrace", "onCreate")
        WindowCompat.setDecorFitsSystemWindows(window, false)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.Transparent.toArgb(), Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.light(Color.Transparent.toArgb(), Color.Transparent.toArgb())
        )
        window.isNavigationBarContrastEnforced = false
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        isHomeLaunch = intent?.hasCategory(Intent.CATEGORY_HOME) == true
        launcherEnabled = LiquidGlassPrefs.launcherModeEnabled(this)
        if (isHomeLaunch) prepareHome()
        setContent {
            val home = isHomeLaunch
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = home
                    isAppearanceLightNavigationBars = home
                }
            }
            LiquidLauncherTheme {
                if (home) LauncherScreen(
                    isWallpaperActive = wallpaperActive,
                    isHomeLaunch = isHomeLaunch,
                    drawerResetSignal = 0,
                    onApplyWallpaper = ::applyLiveWallpaper,
                    onScrollOffset = ::forwardWallpaperOffset,
                    onExit = { finish() }
                ) else LiquidStationStudio(
                    launcherEnabled = launcherEnabled,
                    needsDndAccess = needsDndAccess,
                    onLauncherToggle = ::setLauncherMode,
                    onApplyWallpaper = ::applyLiveWallpaper,
                    onDndAccess = { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) },
                    onResetSlots = { LiquidGlassPrefs.resetWidgetSlots(this) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Log.d("ExitTrace", "onNewIntent")
        setIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            // Returning Home via gesture navigation must not reset Compose state,
            // restart the app-list load, or trigger a recomposition storm.
            Log.d("LaunchTiming", "onNewIntent HOME (zero-reload)")
            if (!isHomeLaunch) {
                isHomeLaunch = true
                prepareHome()
            }
            return
        }
        if (isHomeLaunch) {
            AppRepository.pauseForStudio()
            stopAmbientWatch()
        }
        isHomeLaunch = false
    }

    override fun onStart() {
        super.onStart()
        if (isHomeLaunch) startAmbientWatch()
    }

    private fun startAmbientWatch() {
        if (ambientWatching) return
        ambientWatching = true
        AmbientRateSignal.updatePowerSaveMode(powerManager.isPowerSaveMode)
        AmbientRateSignal.updateThermalRestricted(
            powerManager.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
        )
        ContextCompat.registerReceiver(
            this,
            powerSaveReceiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        powerManager.addThermalStatusListener(thermalListener)
    }

    override fun onResume() {
        super.onResume()
        Log.d("ExitTrace", "onResume")
        Log.d("LaunchTiming", "onResume (zero app reload)")
        if (isHomeLaunch) {
            refreshWallpaperActiveAsync()
            forwardWallpaperOffset(lastScrollOffset)
        }
        needsDndAccess = !getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
    }

    override fun onStop() {
        super.onStop()
        // Live-wallpaper service keeps this process visible, so the system may not
        // deliver TRIM_MEMORY_UI_HIDDEN when the launcher UI leaves the foreground.
        if (isHomeLaunch) AppIconCache.trim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        stopAmbientWatch()
    }

    private fun stopAmbientWatch() {
        if (ambientWatching) {
            ambientWatching = false
            try {
                unregisterReceiver(powerSaveReceiver)
            } catch (_: IllegalArgumentException) {
            }
            powerManager.removeThermalStatusListener(thermalListener)
            AmbientRateSignal.updatePowerSaveMode(false)
            AmbientRateSignal.updateThermalRestricted(false)
        }
    }

    private fun prepareHome() {
        AppRepository.ensureLoaded(applicationContext)
        configureWallpaperSteps()
        refreshWallpaperActiveAsync()
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) startAmbientWatch()
    }

    private fun setLauncherMode(enabled: Boolean) {
        packageManager.setComponentEnabledSetting(
            ComponentName(this, "$packageName.HomeLauncherAlias"),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
        LiquidGlassPrefs.preferences(this).edit()
            .putBoolean(LiquidGlassPrefs.LAUNCHER_MODE_ENABLED, enabled).apply()
        launcherEnabled = enabled
    }

    override fun onDestroy() {
        Log.d("ExitTrace", "onDestroy")
        stopAmbientWatch()
        wallpaperExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun refreshWallpaperActiveAsync() {
        val appContext = applicationContext
        wallpaperExecutor.execute {
            wallpaperActive = AppRepository.isStationWallpaperActive(appContext)
        }
    }

    private fun configureWallpaperSteps() {
        val appContext = applicationContext
        wallpaperExecutor.execute {
            try {
                val step = 1f / (PAGE_COUNT - 1).coerceAtLeast(1)
                WallpaperManager.getInstance(appContext).setWallpaperOffsetSteps(step, 0f)
            } catch (_: Exception) {
                // Wallpaper service may not be ready yet; offsets are still forwarded on scroll.
            }
        }
    }

    private fun forwardWallpaperOffset(offset: Float) {
        lastScrollOffset = offset.coerceIn(0f, 1f)
        val token = window?.decorView?.windowToken ?: return
        val value = lastScrollOffset
        val appContext = applicationContext
        wallpaperExecutor.execute {
            try {
                WallpaperManager.getInstance(appContext).setWallpaperOffsets(token, value, 0f)
            } catch (_: Exception) {
                // Ignore: no live wallpaper attached or window token not yet valid.
            }
        }
    }

    private fun applyLiveWallpaper() {
        val component = ComponentName(this, StationWallpaperService::class.java)
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        }
        try {
            startActivity(direct)
            return
        } catch (_: ActivityNotFoundException) {
            // Fall through to the generic live wallpaper chooser.
        } catch (_: SecurityException) {
            // ColorOS may restrict the direct preview intent; try the chooser.
        } catch (_: Exception) {
            // Fall through to the generic chooser.
        }
        try {
            startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        } catch (_: Exception) {
            Toast.makeText(this, "Unable to open live wallpaper picker on this device", Toast.LENGTH_LONG).show()
        }
    }
}
