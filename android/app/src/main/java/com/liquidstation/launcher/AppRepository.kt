package com.liquidstation.launcher

import android.app.WallpaperManager
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import com.liquidstation.StationWallpaperService
import java.text.Collator
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock

@Immutable
data class AppEntry(
    val label: String,
    val packageName: String,
    val className: String,
    val versionCode: Long,
    val searchLabel: String = label.lowercase(Locale.ROOT)
) {
    val componentName = ComponentName(packageName, className)
    internal val iconKey = "${packageName}@${className}_$versionCode"
}

enum class DockGlyph { PHONE, MESSAGES, BROWSER, CAMERA, APPS }

@Immutable
class DockSlot(
    val glyph: DockGlyph,
    val label: String,
    intent: Intent?,
    val icon: ImageBitmap? = null
) {
    private val launchIntent = intent?.let(::Intent)
    val intent: Intent? get() = launchIntent?.let(::Intent)
}

object AppRepository {
    private const val TAG = "AppRepository"

    // App metadata stays warm across recreation and resume. Package events
    // refresh the catalog independently of drawer icon decoding.
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val appsLoadStarted = AtomicBoolean(false)
    private val packageCallbackRegistered = AtomicBoolean(false)
    private val catalogLock = kotlinx.coroutines.sync.Mutex()
    private val modeLock = Any()
    private var homeEnabled = false
    private var refreshJob: Job? = null
    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()
    private val _dock = MutableStateFlow<List<DockSlot>>(emptyList())
    val dock: StateFlow<List<DockSlot>> = _dock.asStateFlow()
    private val _appsLoaded = MutableStateFlow(false)
    val appsLoaded: StateFlow<Boolean> = _appsLoaded.asStateFlow()

    fun ensureLoaded(context: Context) {
        val enteringHome = synchronized(modeLock) {
            (!homeEnabled).also { homeEnabled = true }
        }
        registerPackageCallback(context)
        if (!appsLoadStarted.compareAndSet(false, true)) {
            if (enteringHome) refresh(context.applicationContext)
            Log.d("LaunchTiming", "ensureLoaded: cached apps=${_apps.value.size}")
            return
        }
        val appContext = context.applicationContext
        appContext.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            override fun onLowMemory() = Unit

            override fun onTrimMemory(level: Int) {
                synchronized(modeLock) {
                    if (homeEnabled && level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
                        AppIconCache.trim(level)
                    }
                }
            }
        })
        refresh(appContext)
    }

    fun pauseForStudio() {
        synchronized(modeLock) {
            homeEnabled = false
            refreshJob?.cancel()
            refreshJob = null
            _dock.value = emptyList()
            AppIconCache.clearForStudio()
        }
    }

    private fun refresh(context: Context) = synchronized(modeLock) {
        if (!homeEnabled) return@synchronized
        refreshJob?.cancel()
        refreshJob = repositoryScope.launch {
            catalogLock.withLock {
                Log.d("LaunchTiming", "app list load start")
                val loadedApps = loadApps(context)
                val slots = resolveDock(context)
                val targets = slots.map { slot ->
                    val component = slot.intent?.component
                    loadedApps.firstOrNull { it.componentName == component }
                        ?: loadedApps.firstOrNull { it.packageName == component?.packageName }
                }
                synchronized(modeLock) {
                    ensureActive()
                    AppIconCache.updateCatalog(loadedApps, targets.filterNotNull())
                    _apps.value = loadedApps
                    _appsLoaded.value = true
                    if (_dock.value.isEmpty()) _dock.value = slots
                }
                AppIconCache.pruneDisk(context)
                val dock = slots.zip(targets) { slot, target ->
                    ensureActive()
                    val icon = target?.let { AppIconCache.load(context, it, pin = true) }
                    DockSlot(slot.glyph, slot.label, slot.intent, icon)
                }
                synchronized(modeLock) {
                    ensureActive()
                    _dock.value = dock
                }
                Log.d("LaunchTiming", "app list load end count=${loadedApps.size}")
            }
        }
    }

    private fun registerPackageCallback(context: Context) {
        if (!packageCallbackRegistered.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(receivedContext: Context?, intent: Intent?) {
                    if (intent?.data?.scheme != "package") return
                    Log.d("LaunchTiming", "package event ${intent.action}")
                    refresh(appContext)
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            ContextCompat.registerReceiver(
                context.applicationContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (error: Exception) {
            Log.w(TAG, "Package-change receiver registration failed", error)
        }
    }

    @Suppress("DEPRECATION")
    fun loadApps(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            pm.queryIntentActivities(intent, 0)
        } catch (_: Exception) {
            emptyList()
        }
        val collator = Collator.getInstance(Locale.getDefault())
        val seen = HashSet<String>()
        val apps = ArrayList<AppEntry>(resolved.size)
        for (info in resolved) {
            val activity = info.activityInfo ?: continue
            if (activity.packageName == context.packageName) continue
            if (!seen.add(activity.packageName)) continue
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                .ifEmpty { activity.packageName }
            val version = try {
                pm.getPackageInfo(activity.packageName, 0).longVersionCode
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                continue
            }
            apps += AppEntry(
                label = label,
                packageName = activity.packageName,
                className = activity.name,
                versionCode = version
            )
        }
        apps.sortWith { a, b -> collator.compare(a.label, b.label) }
        return apps
    }

    fun resolveDock(context: Context): List<DockSlot> = listOf(
        DockSlot(
            DockGlyph.PHONE, "Phone",
            resolvePackage(context, listOf(
                "com.android.dialer", "com.google.android.dialer", "com.coloros.contacts",
                "com.oppo.dialer", "com.android.contacts"
            )) ?: Intent(Intent.ACTION_DIAL, Uri.parse("tel:"))
        ),
        DockSlot(
            DockGlyph.MESSAGES, "Messages",
            resolvePackage(context, listOf(
                "com.android.mms", "com.google.android.apps.messaging", "com.coloros.mms",
                "com.oppo.mms", "com.android.messaging"
            )) ?: Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
        ),
        DockSlot(
            DockGlyph.BROWSER, "Browser",
            resolvePackage(context, listOf(
                "com.heytap.browser", "com.android.browser", "com.android.chrome",
                "com.coloros.browser", "com.oppo.browser", "org.mozilla.firefox"
            )) ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
        ),
        DockSlot(
            DockGlyph.CAMERA, "Camera",
            resolvePackage(context, listOf(
                "com.oplus.camera", "com.oppo.camera", "com.coloros.camera",
                "com.android.camera2", "com.android.camera", "com.google.android.GoogleCamera"
            )) ?: Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        ),
        DockSlot(DockGlyph.APPS, "Apps", null)
    )

    private fun resolvePackage(context: Context, packages: List<String>): Intent? {
        val pm = context.packageManager
        for (pkg in packages) {
            val launch = try {
                pm.getLaunchIntentForPackage(pkg)
            } catch (_: Exception) {
                null
            }
            if (launch != null) return launch
        }
        return null
    }

    fun launchApp(context: Context, app: AppEntry): Boolean {
        // Preferred: the system-resolved MAIN/LAUNCHER entry. This handles
        // activity-aliases (e.g. Instagram's MainTabActivity alias) and
        // disabled duplicate entries that an explicit first-seen component
        // can miss. Falls back to that explicit component if needed.
        val resolved = try {
            context.packageManager.getLaunchIntentForPackage(app.packageName)
        } catch (error: Exception) {
            Log.w(TAG, "getLaunchIntentForPackage failed for ${app.packageName}", error)
            null
        }
        if (resolved != null && launchIntent(context, resolved)) return true
        val explicit = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(app.packageName, app.className)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (launchIntent(context, explicit)) return true
        Log.e(TAG, "Unable to launch ${app.packageName}/${app.className}")
        return false
    }

    fun launchIntent(context: Context, intent: Intent): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (error: Exception) {
            Log.w(TAG, "startActivity failed: $intent", error)
            false
        }
    }

    fun isStationWallpaperActive(context: Context): Boolean {
        return try {
            val info = WallpaperManager.getInstance(context).wallpaperInfo ?: return false
            val component = info.component ?: return false
            component.packageName == context.packageName &&
                component.className == StationWallpaperService::class.java.name
        } catch (_: Exception) {
            false
        }
    }
}
