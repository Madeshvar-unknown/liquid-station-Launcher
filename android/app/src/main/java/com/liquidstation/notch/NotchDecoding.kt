package com.liquidstation.notch

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.service.notification.StatusBarNotification
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.roundToInt

internal const val ALBUM_ART_MAX_PX = 160
internal const val TITLE_MAX_CHARS = 60
internal const val TEXT_MAX_CHARS = 100
private const val SMALL_ICON_MAX_PX = 72

internal fun Bitmap.downscaleForNotch(maxSize: Int): Bitmap {
    val maxDim = maxOf(width, height)
    if (maxDim <= maxSize) return this
    val scale = maxSize.toFloat() / maxDim
    val targetW = (width * scale).roundToInt().coerceAtLeast(1)
    val targetH = (height * scale).roundToInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(this, targetW, targetH, true)
}

internal fun decodeAlbumArt(source: Bitmap?): ImageBitmap? {
    if (source == null) return null
    return try {
        source.downscaleForNotch(ALBUM_ART_MAX_PX).asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}

internal fun decodeSmallIcon(context: Context, icon: Icon?): ImageBitmap? {
    if (icon == null) return null
    return try {
        val drawable: Drawable = icon.loadDrawable(context) ?: return null
        val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: 48
        val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: 48
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
        bitmap.downscaleForNotch(SMALL_ICON_MAX_PX).asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}

internal fun extractNotificationTitle(notification: Notification): String {
    val extras = notification.extras
    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
    if (title.isNotEmpty()) return title
    return extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
}

internal fun extractNotificationText(notification: Notification): String {
    val extras = notification.extras
    val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
    if (text.isNotEmpty()) return text
    val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
    if (big.isNotEmpty()) return big
    return extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()?.trim().orEmpty()
}

internal fun isUserRelevantNotification(
    sbn: StatusBarNotification,
    ownPackage: String,
    importance: Int?
): Boolean {
    val pkg = sbn.packageName ?: return false
    if (pkg == ownPackage || pkg == "android" || pkg == "com.android.systemui") return false
    val notification = sbn.notification ?: return false
    if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return false
    if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
    when (notification.category) {
        Notification.CATEGORY_TRANSPORT,
        Notification.CATEGORY_CALL,
        Notification.CATEGORY_NAVIGATION,
        Notification.CATEGORY_PROGRESS -> return false
    }
    if (notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return false
    if (importance != null && importance <= NotificationManager.IMPORTANCE_LOW) return false
    return extractNotificationTitle(notification).isNotEmpty() ||
        extractNotificationText(notification).isNotEmpty()
}

internal fun resolveAppName(context: Context, packageName: String, cache: MutableMap<String, String>): String {
    cache[packageName]?.let { return it }
    val label = try {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(packageName, 0)
        pm.getApplicationLabel(info).toString().trim().ifEmpty { packageName }
    } catch (_: Exception) {
        packageName
    }
    cache[packageName] = label
    return label
}
