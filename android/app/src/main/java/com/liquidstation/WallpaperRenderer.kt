package com.liquidstation

import android.content.res.AssetManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.os.Handler
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import com.liquidstation.engine.NativeBridge

// All methods, including the lazy Choreographer lookup, run on the engine's GL thread.
internal class WallpaperRenderer(
    private val assets: AssetManager,
    private val handler: Handler
) : Choreographer.FrameCallback {
    private val choreographer by lazy { Choreographer.getInstance() }
    private var active = false
    var ambientRate: AmbientRate = AmbientRateSignal.powerState.value.ambientRate
        private set
    private var surface: Surface? = null
    private var width = 0
    private var height = 0
    private var lastFrame = 0L
    private var retries = 0
    private var egl: EglWindow? = null
    private val retry = Runnable { start() }
    var offset = 0.5f

    fun setActive(value: Boolean) {
        active = value
        stopCallbacks()
        if (active) start()
    }

    fun attach(window: Surface, w: Int, h: Int) {
        if (w <= 0 || h <= 0 || !window.isValid) {
            detach()
            return
        }
        if (surface !== window) detach()
        surface = window
        width = w
        height = h
        stopCallbacks()
        if (egl != null) NativeBridge.nativeResize(w, h)
        if (active) start()
    }

    fun touch(x: Float, y: Float, action: Int) {
        if (active && egl != null) NativeBridge.nativeOnTouch(x, y, action)
    }

    private fun start() {
        val window = surface ?: return
        if (!active || !window.isValid) return
        try {
            if (egl == null) {
                val session = EglWindow()
                egl = session
                session.open(window)
                NativeBridge.nativeInit(assets, width, height)
                session.initialized = true
            }
            choreographer.postFrameCallback(this)
        } catch (error: RuntimeException) {
            recover(error)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!active || egl == null || surface?.isValid != true) return
        // Hook for Ticket 5.2's Choreographer governor (15 FPS reduced / 20 FPS idle).
        ambientRate = AmbientRateSignal.powerState.value.ambientRate
        val dt = if (lastFrame == 0L) 0f else (frameTimeNanos - lastFrame) * 1e-9f
        lastFrame = frameTimeNanos
        try {
            NativeBridge.nativeRender(dt, offset, 0f)
            retries = 0
            choreographer.postFrameCallback(this)
        } catch (error: RuntimeException) {
            recover(error)
        }
    }

    private fun recover(error: RuntimeException) {
        Log.e("StationGL", "Wallpaper render session failed", error)
        egl?.close()
        egl = null
        lastFrame = 0L
        if (active && retries++ < 3) handler.postDelayed(retry, 250L)
    }

    private fun stopCallbacks() {
        handler.removeCallbacks(retry)
        choreographer.removeFrameCallback(this)
        lastFrame = 0L
        retries = 0
    }

    fun detach() {
        stopCallbacks()
        surface = null
        egl?.close()
        egl = null
    }
}

private class EglWindow {
    private var display = EGL14.EGL_NO_DISPLAY
    private var context = EGL14.EGL_NO_CONTEXT
    private var window = EGL14.EGL_NO_SURFACE
    var initialized = false

    fun open(surface: Surface) {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        checkEgl(display != EGL14.EGL_NO_DISPLAY)
        checkEgl(EGL14.eglInitialize(display, null, 0, null, 0))
        val es3Bit = 0x0040 // EGL_OPENGL_ES3_BIT_KHR
        val attributes = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, es3Bit,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        checkEgl(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0))
        val config = checkNotNull(configs[0]) { "No GLES 3 window config" }
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0
        )
        checkEgl(context != EGL14.EGL_NO_CONTEXT)
        window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        checkEgl(window != EGL14.EGL_NO_SURFACE)
        checkEgl(EGL14.eglMakeCurrent(display, window, window, context))
    }

    private fun checkEgl(success: Boolean) {
        check(success) { "EGL error 0x${EGL14.eglGetError().toString(16)}" }
    }

    fun close() {
        if (initialized) NativeBridge.nativeDestroy()
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
        EGL14.eglReleaseThread()
    }
}
