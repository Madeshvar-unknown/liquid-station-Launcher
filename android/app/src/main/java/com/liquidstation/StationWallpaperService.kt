package com.liquidstation

import android.content.BroadcastReceiver
import android.content.Context
import com.liquidstation.widget.VisibleWidgetEvents
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import java.util.concurrent.CountDownLatch
import java.lang.ref.WeakReference

class StationWallpaperService : WallpaperService() {
    companion object {
        internal var firstPage = false
            private set
    }

    // One bus listener serves both the installed wallpaper and picker preview.
    private val engines = mutableSetOf<StationEngine>()
    private val mainHandler = Handler(android.os.Looper.getMainLooper())
    private val rippleCallback: (Float, Float) -> Unit = { x, y ->
        mainHandler.post { engines.forEach { it.ripple(x, y) } }
    }
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key.startsWith("glass_")) updateGlass()
    }
    private var glass = FloatArray(0)

    // The wallpaper also runs under other launchers. Share one power watch
    // across the installed engine and preview, only while either is awake.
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

    private fun updateAmbientWatch() {
        if (engines.any { it.isActive }) startAmbientWatch() else stopAmbientWatch()
    }

    override fun onCreate() {
        super.onCreate()
        LiquidGlassPrefs.preferences(this).registerOnSharedPreferenceChangeListener(preferenceListener)
        LiquidRippleBus.listener = WeakReference(rippleCallback)
        updateGlass()
    }

    private fun updateGlass() {
        // Fixed JNI layout: four packed LTRB rectangles followed by four radii.
        val data = FloatArray(20)
        var count = 0
        for (slot in 0..3) {
            if (!LiquidGlassPrefs.glassEnabled(this, slot)) continue
            val parts = LiquidGlassPrefs.glassRect(this, slot).split(',')
            if (parts.size != 4) continue
            val rect = parts.mapNotNull { it.trim().toFloatOrNull() }
            if (rect.size != 4 || rect.any { it !in 0f..1f } ||
                rect[0] >= rect[2] || rect[1] >= rect[3]) continue
            val radius = LiquidGlassPrefs.glassRadius(this, slot)
            if (!radius.isFinite()) continue
            for (i in 0..3) data[count * 4 + i] = rect[i]
            data[16 + count] = radius.coerceIn(0f, 0.5f)
            count++
        }
        if (glass.contentEquals(data)) return
        glass = data
        engines.forEach { it.setGlass(data) }
    }

    override fun onDestroy() {
        LiquidGlassPrefs.preferences(this).unregisterOnSharedPreferenceChangeListener(preferenceListener)
        if (LiquidRippleBus.listener?.get() === rippleCallback) LiquidRippleBus.listener = null
        mainHandler.removeCallbacksAndMessages(null)
        stopAmbientWatch()
        engines.clear()
        super.onDestroy()
    }

    override fun onCreateEngine(): Engine = StationEngine()

    private inner class StationEngine : Engine() {
        private val thread = HandlerThread("StationGL").apply { start() }
        private val handler = Handler(thread.looper)
        private val renderer = WallpaperRenderer(assets, handler)
        private var visible = false
        private var pageOne = false
        private var awake = false
        val isActive get() = visible && awake
        private val empty = FloatArray(20)
        private val widgetEvents = VisibleWidgetEvents(this@StationWallpaperService)

        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                updateVisibility(intent.action != Intent.ACTION_SCREEN_OFF && powerManager.isInteractive)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            engines.add(this)
            setGlass(glass)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)
            registerReceiver(screenReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            })
        }

        fun setGlass(data: FloatArray) {
            val enabled = !isPreview && pageOne && visible && awake &&
                resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT &&
                !getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
            if (!isPreview) firstPage = enabled
            val zones = if (enabled) data else empty
            handler.post { renderer.updateGlass(zones) }
        }

        fun ripple(x: Float, y: Float) {
            handler.post { renderer.ripple(x, y) }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            updateVisibility(powerManager.isInteractive)
        }

        private fun updateVisibility(interactive: Boolean) {
            awake = interactive
            setGlass(glass)
            updateAmbientWatch()
            val active = isActive
            handler.post { renderer.setActive(active) }
            if (!isPreview) widgetEvents.setVisible(active)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            val surface = holder.surface
            handler.post { renderer.attach(surface, width, height) }
        }

        override fun onOffsetsChanged(
            xOffset: Float, yOffset: Float, xOffsetStep: Float, yOffsetStep: Float,
            xPixelOffset: Int, yPixelOffset: Int
        ) {
            val first = xOffset == 0f && xOffsetStep > 0f
            if (first != pageOne) {
                pageOne = first
                setGlass(glass)
            }
            handler.post { renderer.offset = xOffset.coerceIn(0f, 1f) }
        }

        override fun onTouchEvent(event: MotionEvent) {
            // MotionEvent belongs to the framework and may be recycled immediately.
            val x = event.x
            val y = event.y
            val action = event.actionMasked
            handler.post { renderer.touch(x, y, action) }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            // SurfaceHolder requires all rendering to stop before this callback returns.
            val detached = CountDownLatch(1)
            if (handler.post {
                    try {
                        renderer.detach()
                    } finally {
                        detached.countDown()
                    }
                }) {
                detached.await()
            }
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            if (!isPreview) firstPage = false
            engines.remove(this)
            updateAmbientWatch()
            widgetEvents.setVisible(false)
            unregisterReceiver(screenReceiver)
            handler.post {
                renderer.destroy()
                thread.quitSafely()
            }
            super.onDestroy()
        }
    }
}
