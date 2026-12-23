package com.liquidstation.launcher

import android.app.WallpaperManager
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.liquidstation.StationWallpaperService
import java.text.Collator
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@Immutable
data class AppEntry(
    val label: String,
    val packageName: String,
    val className: String,
    val componentKey: String,
    val icon: ImageBitmap?
)

enum class DockGlyph { PHONE, MESSAGES, BROWSER, CAMERA, APPS }

data class DockSlot(
    val glyph: DockGlyph,
    val label: String,
    val intent: Intent?
)

object AppRepository {
    private const val TAG = "AppRepository"

    // Process-scoped cache: the app list/icons load ONCE per process and stay
    // warm across activity recreation, onNewIntent and onResume. Refresh only
    // happens on real package install/remove/change events (below).
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val appsLoadStarted = AtomicBoolean(false)
    private val packageCallbackRegistered = AtomicBoolean(false)
    private var packageCallback: BroadcastReceiver? = null
    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()
    private val _dock = MutableStateFlow<List<DockSlot>>(emptyList())
    val dock: StateFlow<List<DockSlot>> = _dock.asStateFlow()
    private val _appsLoaded = MutableStateFlow(false)
    val appsLoaded: StateFlow<Boolean> = _appsLoaded.asStateFlow()

    fun ensureLoaded(context: Context) {
        registerPackageCallback(context)
        if (!appsLoadStarted.compareAndSet(false, true)) {
            Log.d("LaunchTiming", "ensureLoaded: cached apps=${_apps.value.size}")
            return
        }
        Log.d("LaunchTiming", "app list load start")
        val appContext = context.applicationContext
        repositoryScope.launch {
            val loadedApps = loadApps(appContext)
            val loadedDock = resolveDock(appContext)
            _apps.value = loadedApps
            _dock.value = loadedDock
            _appsLoaded.value = true
            Log.d("LaunchTiming", "app list load end count=${loadedApps.size}")
        }
    }

    fun refresh(context: Context) {
        Log.d("LaunchTiming", "app list refresh (package changed)")
        val appContext = context.applicationContext
        repositoryScope.launch {
            _apps.value = loadApps(appContext)
            _dock.value = resolveDock(appContext)
            _appsLoaded.value = true
            Log.d("LaunchTiming", "app list refresh end count=${_apps.value.size}")
        }
    }

    private fun registerPackageCallback(context: Context) {
        if (!packageCallbackRegistered.compareAndSet(false, true)) return
        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(receivedContext: Context?, intent: Intent?) {
                    if (intent?.data?.scheme != "package") return
                    Log.d("LaunchTiming", "package event ${intent.action}")
                    refresh(context)
                }
            }
            packageCallback = receiver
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
        val iconPx = (64f * context.resources.displayMetrics.density).roundToInt().coerceIn(64, 144)
        val collator = Collator.getInstance(Locale.getDefault())
        val seen = HashSet<String>()
        val apps = ArrayList<AppEntry>(resolved.size)
        for (info in resolved) {
            val activity = info.activityInfo ?: continue
            if (activity.packageName == context.packageName) continue
            if (!seen.add(activity.packageName)) continue
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                .ifEmpty { activity.packageName }
            val icon = try {
                info.loadIcon(pm)?.toBitmap(iconPx, iconPx)?.asImageBitmap()
            } catch (_: Throwable) {
                null
            }
            apps += AppEntry(
                label = label,
                packageName = activity.packageName,
                className = activity.name,
                componentKey = "${activity.packageName}/${activity.name}",
                icon = icon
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
