package com.liquidstation.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Build
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal object AppIconCache {
    private const val ICON_SIZE = 144
    private const val ICON_BYTES = ICON_SIZE * ICON_SIZE * 4
    // Bounded at ~4.4 MiB (~4-6 MiB budget), up to 56 cached icons.
    private const val MAX_DRAWER_BYTES = 56 * ICON_BYTES
    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(4)
    private val locks = Array(32) { Mutex() }
    private val stateLock = Any()
    private val drawer = object : LruCache<String, ImageBitmap>(MAX_DRAWER_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            val bytes = value.asAndroidBitmap().allocationByteCount
            return if (bytes > 0) bytes else ICON_BYTES
        }
    }
    private val pinned = mutableMapOf<String, ImageBitmap>()
    private var validKeys = emptySet<String>()
    private var dockKeys = emptySet<String>()
    private var drawerJob = SupervisorJob()

    fun peek(app: AppEntry): ImageBitmap? = synchronized(stateLock) {
        pinned[app.iconKey] ?: drawer.get(app.iconKey)
    }

    suspend fun load(context: Context, app: AppEntry, pin: Boolean = false): ImageBitmap? {
        if (pin) return withContext(io) { loadIcon(context, app, null) }
        val request = synchronized(stateLock) {
            val job = drawerJob
            CoroutineScope(io + job).async { loadIcon(context, app, job) }
        }
        return try {
            request.await()
        } finally {
            request.cancel()
        }
    }

    private suspend fun loadIcon(
        context: Context,
        app: AppEntry,
        job: Job?
    ): ImageBitmap? {
        val key = app.iconKey
        return locks[(key.hashCode() and Int.MAX_VALUE) % locks.size].withLock {
            synchronized(stateLock) {
                if (key !in validKeys || (job != null && job !== drawerJob)) return@withLock null
            }
            val image = peek(app) ?: readOrCreate(context.applicationContext, app)
            coroutineContext.ensureActive()
            synchronized(stateLock) {
                if (key !in validKeys || (job != null && job !== drawerJob)) return@withLock null
                if (image != null) {
                    if (key in dockKeys) pinned[key] = image else drawer.put(key, image)
                }
                image
            }
        }
    }

    // Called off the main thread, before publishing the corresponding metadata.
    fun updateCatalog(apps: List<AppEntry>, dock: List<AppEntry>) {
        val current = (apps + dock).mapTo(HashSet()) { it.iconKey }
        val dockOnly = dock.mapTo(HashSet()) { it.iconKey }
        synchronized(stateLock) {
            validKeys = current
            dockKeys = dockOnly
            pinned.keys.retainAll(dockOnly)
            for (key in drawer.snapshot().keys) {
                if (key !in current || key in dockOnly) {
                    val image = drawer.remove(key)
                    if (image != null && key in dockOnly) pinned[key] = image
                }
            }
        }
    }

    fun pruneDisk(context: Context) {
        val current = synchronized(stateLock) { validKeys }
        if (current.isEmpty()) return
        File(context.cacheDir, "icons").listFiles()?.forEach { file ->
            if (file.extension == "webp" && file.nameWithoutExtension !in current) file.delete()
        }
    }

    fun clearForStudio() {
        val previous = synchronized(stateLock) {
            validKeys = emptySet()
            dockKeys = emptySet()
            pinned.clear()
            drawer.evictAll()
            drawerJob.also { drawerJob = SupervisorJob() }
        }
        previous.cancel()
    }

    fun trim(level: Int) {
        val previous = synchronized(stateLock) {
            val job = drawerJob
            drawerJob = SupervisorJob()
            val before = drawer.size()
            // Drop all non-dock icons; the 5 pinned dock icons and disk WebP cache stay warm.
            drawer.evictAll()
            Log.i("AppIconCache", "trim level=$level freedBytes=$before pinned=${pinned.size}")
            job
        }
        previous.cancel()
    }

    private suspend fun readOrCreate(context: Context, app: AppEntry): ImageBitmap? {
        val dir = File(context.cacheDir, "icons")
        val file = File(dir, "${app.iconKey}.webp")
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.HARDWARE
            inMutable = false
        }
        fun decode(): ImageBitmap? {
            val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return null
            return if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.asImageBitmap()
            else {
                bitmap.recycle()
                null
            }
        }
        return try {
            if (file.isFile) decode()?.let { return it }
            coroutineContext.ensureActive()
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            val drawable = pm.getActivityInfo(ComponentName(app.packageName, app.className), 0)
                .loadIcon(pm)
            dir.mkdirs()
            val temporary = File.createTempFile("icon", ".tmp", dir)
            try {
                val software = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
                try {
                    drawable.setBounds(0, 0, ICON_SIZE, ICON_SIZE)
                    drawable.draw(Canvas(software))
                    val format = if (Build.VERSION.SDK_INT >= 30) {
                        Bitmap.CompressFormat.WEBP_LOSSLESS
                    } else {
                        // BitmapFactory identifies PNG by its header on API 29.
                        Bitmap.CompressFormat.PNG
                    }
                    temporary.outputStream().use {
                        if (!software.compress(format, 100, it)) throw IOException("Icon encode failed")
                    }
                } finally {
                    software.recycle()
                }
                coroutineContext.ensureActive()
                synchronized(stateLock) {
                    if (app.iconKey !in validKeys || !temporary.renameTo(file)) return null
                }
                decode()
            } finally {
                temporary.delete()
            }
        } catch (error: IOException) {
            Log.w("AppIconCache", "Icon cache I/O failed for ${app.packageName}", error)
            null
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: Resources.NotFoundException) {
            null
        } catch (error: IllegalArgumentException) {
            Log.w("AppIconCache", "Cannot rasterize icon for ${app.packageName}", error)
            null
        }
    }
}
