package com.liquidstation

import android.content.res.AssetManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.os.Build
import android.os.Handler
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import com.liquidstation.engine.NativeBridge
import kotlin.math.roundToInt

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
    private var lastRenderFrameNanos = 0L
    private var retries = 0
    private var burstUntilNanos = 0L
    private var lastRenderedOffset = Float.NaN
    private val burstWindowNs = 600_000_000L
    private var glass: FloatArray? = null
    private var glassDirty = false
    private var lastCallbackNanos = 0L
    private val vsyncDeltasNs = LongArray(8)
    private val sortedDeltas = LongArray(8)
    private var sampleCount = 0
    private var sampleIndex = 0
    private var lastFrameRateVote = 0
    private var egl: EglWindow? = null
    private val retry = Runnable { start() }
    var offset = 0.5f

    fun setActive(value: Boolean) {
        active = value
        stopCallbacks()
        if (active) start()
    }

    fun attach(window: Surface, w: Int, h: Int) {
        Log.d("ExitTrace", "surface attached ${w}x$h")
        if (w <= 0 || h <= 0 || !window.isValid) {
            detach()
            return
        }
        if (surface !== window) detach()
        surface = window
        width = w
        height = h
        stopCallbacks()
        if (egl?.hasWindow == true) NativeBridge.nativeResize(w, h)
        if (active) start()
    }

    fun touch(x: Float, y: Float, action: Int) {
        if (active && egl?.hasWindow == true) {
            burstUntilNanos = System.nanoTime() + burstWindowNs
            NativeBridge.nativeOnTouch(x, y, action)
            if (action == android.view.MotionEvent.ACTION_DOWN) ripple(x / width, y / height)
        }
    }

    fun ripple(x: Float, y: Float) {
        if (!active || egl?.hasWindow != true || !x.isFinite() || !y.isFinite()) return
        burstUntilNanos = System.nanoTime() + burstWindowNs
        NativeBridge.nativeRipple(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
    }

    fun updateGlass(data: FloatArray) {
        glass = data
        glassDirty = true
        if (active && egl?.hasWindow == true) uploadGlass()
    }

    private fun uploadGlass() {
        if (!glassDirty) return
        NativeBridge.nativeSetGlass(glass ?: return)
        glassDirty = false
    }

    private fun start() {
        val window = surface ?: return
        if (!active || !window.isValid) return
        try {
            val session = egl
            if (session == null) {
                val created = EglWindow()
                egl = created
                created.open(window)
                NativeBridge.nativeInit(assets, width, height)
                created.initialized = true
                glassDirty = true
            } else if (!session.hasWindow) {
                // Re-attach the preserved EGL context/textures to the new Surface
                // without re-reading or re-uploading station_bg.astc.
                session.attachWindow(window)
                NativeBridge.nativeResize(width, height)
            }
            uploadGlass()
            choreographer.postFrameCallback(this)
        } catch (error: RuntimeException) {
            recover(error)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!active || egl == null || surface?.isValid != true) return
        ambientRate = AmbientRateSignal.powerState.value.ambientRate

        // Track the real vsync period (median of the last 8 sane deltas) so the
        // integer skip divider lands exactly on 15/20 FPS at 60/90/120 Hz.
        if (lastCallbackNanos != 0L) {
            val delta = frameTimeNanos - lastCallbackNanos
            if (delta in 2_000_000L..100_000_000L) {
                vsyncDeltasNs[sampleIndex] = delta
                sampleIndex = (sampleIndex + 1) % vsyncDeltasNs.size
                sampleCount = minOf(sampleCount + 1, vsyncDeltasNs.size)
            }
        }
        lastCallbackNanos = frameTimeNanos
        val vsyncNs = medianVsyncNs()

        val bursting = frameTimeNanos <= burstUntilNanos || offset != lastRenderedOffset
        val targetFps = if (bursting) (1_000_000_000.0 / vsyncNs).toInt().coerceIn(60, 120)
            else ambientRate.idleFps
        voteFrameRate(targetFps)

        // A 16,666,667 ns display period must still give 3 vsyncs at 20 FPS.
        val divider = if (bursting) 1
            else ((1_000_000_000.0 / targetFps) / vsyncNs).roundToInt().coerceAtLeast(1)
        val intervalNs = divider * vsyncNs
        if (lastRenderFrameNanos != 0L &&
            frameTimeNanos - lastRenderFrameNanos < intervalNs - vsyncNs / 2
        ) {
            choreographer.postFrameCallback(this)
            return
        }
        val dt = if (lastRenderFrameNanos == 0L) 0f
            else ((frameTimeNanos - lastRenderFrameNanos) * 1e-9f).coerceIn(0f, 0.1f)
        lastRenderFrameNanos = frameTimeNanos
        lastRenderedOffset = offset
        try {
            // Third float slot carries the reduced-ambient (15 FPS) flag for Rust.
            val reduced = if (ambientRate == AmbientRate.REDUCED) 1f else 0f
            NativeBridge.nativeRender(dt, offset, reduced)
            retries = 0
            choreographer.postFrameCallback(this)
        } catch (error: RuntimeException) {
            recover(error)
        }
    }

    private fun medianVsyncNs(): Long {
        if (sampleCount == 0) return 8_333_333L
        vsyncDeltasNs.copyInto(sortedDeltas, endIndex = sampleCount)
        sortedDeltas.sort(0, sampleCount)
        val mid = sampleCount / 2
        return if (sampleCount % 2 == 1) sortedDeltas[mid]
            else (sortedDeltas[mid - 1] + sortedDeltas[mid]) / 2
    }

    private fun voteFrameRate(targetFps: Int) {
        if (targetFps == lastFrameRateVote) return
        lastFrameRateVote = targetFps
        val window = surface ?: return
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> window.setFrameRate(
                    targetFps.toFloat(),
                    Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                    Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS,
                )
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> window.setFrameRate(
                    targetFps.toFloat(),
                    Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                )
                else -> Unit
            }
        }
    }

    private fun recover(error: RuntimeException) {
        Log.e("StationGL", "Wallpaper render session failed", error)
        egl?.close()
        egl = null
        lastRenderFrameNanos = 0L
        if (active && retries++ < 3) handler.postDelayed(retry, 250L)
    }

    private fun stopCallbacks() {
        handler.removeCallbacks(retry)
        choreographer.removeFrameCallback(this)
        lastRenderFrameNanos = 0L
        lastCallbackNanos = 0L
        sampleCount = 0
        sampleIndex = 0
        retries = 0
    }

    fun detach() {
        Log.d("ExitTrace", "surface detached")
        // Preserve the EGL context and GL textures; only release the window Surface.
        stopCallbacks()
        surface = null
        egl?.releaseWindow()
    }

    fun destroy() {
        stopCallbacks()
        surface = null
        egl?.close()
        egl = null
    }
}

private class EglWindow {
    private var display = EGL14.EGL_NO_DISPLAY
    private var context = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var window = EGL14.EGL_NO_SURFACE
    var initialized = false

    val hasWindow: Boolean get() = window != EGL14.EGL_NO_SURFACE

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
        val chosen = checkNotNull(configs[0]) { "No GLES 3 window config" }
        config = chosen
        context = EGL14.eglCreateContext(
            display, chosen, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0
        )
        checkEgl(context != EGL14.EGL_NO_CONTEXT)
        attachWindow(surface)
        // EGL_KHR_partial_update probe: animated damage (sky clouds, water
        // strip, branch sway, falling petals) spans the whole frame, so the
        // tracked damage union is the full surface. Cleanly bypass damage
        // regions and always draw full frames (zero smear/tile trails).
        val extensions = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS) ?: ""
        val partialSupported = "EGL_KHR_partial_update" in extensions ||
            "EGL_EXT_buffer_age" in extensions
        val age = IntArray(1)
        val ageKnown = EGL14.eglQuerySurface(display, window, 0x313D, age, 0) // EGL_BUFFER_AGE_KHR
        Log.i(
            "StationGL",
            "EGL_KHR_partial_update supported=$partialSupported " +
                "bufferAge=${if (ageKnown) age[0] else "n/a"}; bypassed (full-frame damage)"
        )
    }

    fun attachWindow(surface: Surface) {
        val chosen = checkNotNull(config) { "No EGL config" }
        releaseWindow()
        window = EGL14.eglCreateWindowSurface(display, chosen, surface, intArrayOf(EGL14.EGL_NONE), 0)
        checkEgl(window != EGL14.EGL_NO_SURFACE)
        checkEgl(EGL14.eglMakeCurrent(display, window, window, context))
    }

    fun releaseWindow() {
        if (window != EGL14.EGL_NO_SURFACE) {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(
                    display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
                )
                EGL14.eglDestroySurface(display, window)
            }
            window = EGL14.EGL_NO_SURFACE
        }
    }

    private fun checkEgl(success: Boolean) {
        check(success) { "EGL error 0x${EGL14.eglGetError().toString(16)}" }
    }

    fun close() {
        if (initialized) {
            NativeBridge.nativeDestroy()
            initialized = false
        }
        releaseWindow()
        if (display != EGL14.EGL_NO_DISPLAY) {
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
        EGL14.eglReleaseThread()
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        config = null
    }
}
