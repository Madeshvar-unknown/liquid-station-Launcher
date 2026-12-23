package com.liquidstation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import java.util.concurrent.CountDownLatch

class StationWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = StationEngine()

    private inner class StationEngine : Engine() {
        private val thread = HandlerThread("StationGL").apply { start() }
        private val handler = Handler(thread.looper)
        private val renderer = WallpaperRenderer(assets, handler)
        private val power = getSystemService(PowerManager::class.java)
        private var visible = false

        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                updateVisibility(intent.action == Intent.ACTION_SCREEN_ON && power.isInteractive)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)
            registerReceiver(screenReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            })
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            updateVisibility(power.isInteractive)
        }

        private fun updateVisibility(interactive: Boolean) {
            val active = visible && interactive
            handler.post { renderer.setActive(active) }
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
            unregisterReceiver(screenReceiver)
            handler.post {
                renderer.destroy()
                thread.quitSafely()
            }
            super.onDestroy()
        }
    }
}
