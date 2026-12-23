package com.liquidstation.launcher

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.liquidstation.StationWallpaperService
import java.text.Collator
import java.util.Locale
import kotlin.math.roundToInt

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
    @Suppress("DEPRECATION")
    fun loadApps(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            pm.queryIntentActivities(intent, 0)
        } catch (_: Exception) {
            emptyList()
        }
        val iconPx = (64f * context.resources.displayMetrics.density).roundToInt().coerceAtLeast(64)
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
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(app.packageName, app.className)
        }
        return launchIntent(context, intent)
    }

    fun launchIntent(context: Context, intent: Intent): Boolean {
        return try {
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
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
