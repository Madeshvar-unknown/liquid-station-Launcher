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
import java.util.concurrent.CountDownLatch
import java.lang.ref.WeakReference

class StationWallpaperService : WallpaperService() {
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
        engines.clear()
        super.onDestroy()
    }

    override fun onCreateEngine(): Engine = StationEngine()

    private inner class StationEngine : Engine() {
        private val thread = HandlerThread("StationGL").apply { start() }
        private val handler = Handler(thread.looper)
        private val renderer = WallpaperRenderer(assets, handler)
        private val power = getSystemService(PowerManager::class.java)
        private var visible = false
        private val widgetEvents = VisibleWidgetEvents(this@StationWallpaperService)

        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                updateVisibility(intent.action == Intent.ACTION_SCREEN_ON && power.isInteractive)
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
            })
        }

        fun setGlass(data: FloatArray) {
            handler.post { renderer.updateGlass(data) }
        }

        fun ripple(x: Float, y: Float) {
            handler.post { renderer.ripple(x, y) }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            updateVisibility(power.isInteractive)
        }

        private fun updateVisibility(interactive: Boolean) {
            val active = visible && interactive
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
            engines.remove(this)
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
