package com.liquidstation.notch

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Immutable
data class MediaState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val albumArt: ImageBitmap? = null,
    val packageName: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val lastPositionUpdateElapsedMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val playPause: () -> Unit = {},
    val skipNext: () -> Unit = {},
    val skipPrevious: () -> Unit = {},
    val seekTo: (Long) -> Unit = {}
)

@Immutable
data class NotificationPreview(
    val key: String = "",
    val appName: String = "",
    val title: String = "",
    val text: String = "",
    val smallIcon: ImageBitmap? = null,
    val packageName: String = "",
    val contentIntent: android.app.PendingIntent? = null
)

@Immutable
sealed interface NotchItem {
    val key: String

    @Immutable
    data class Media(val media: MediaState) : NotchItem {
        override val key: String get() = MEDIA_KEY
    }

    @Immutable
    data class Notification(val preview: NotificationPreview) : NotchItem {
        override val key: String get() = preview.key
    }

    companion object {
        const val MEDIA_KEY = "notch.media"
    }
}

/**
 * Lightweight immutable state holder bridging [com.liquidstation.StationNotificationListener]
 * and the launcher UI. All state is exposed as read-only [StateFlow]s.
 */
object NotchStateRepository {
    private const val NOTIFICATION_TTL_MS = 30_000L
    private const val MAX_NOTCH_ITEMS = 6

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _mediaState = MutableStateFlow(MediaState())
    val mediaState: StateFlow<MediaState> = _mediaState.asStateFlow()

    private val _notchItems = MutableStateFlow<List<NotchItem>>(emptyList())
    val notchItems: StateFlow<List<NotchItem>> = _notchItems.asStateFlow()

    private val _hasNotificationAccess = MutableStateFlow(false)
    val hasNotificationAccess: StateFlow<Boolean> = _hasNotificationAccess.asStateFlow()

    @Volatile
    private var notchExpanded = false
    private val dismissedNotificationKeys = HashSet<String>()
    private val viewedNotificationKeys = HashSet<String>()
    private val expiryRunnables = HashMap<String, Runnable>()
    private val notificationQueue = LinkedHashMap<String, NotificationPreview>()

    fun hasNotificationAccess(context: Context): Boolean = try {
        NotificationManagerCompat.getEnabledListenerPackages(context.applicationContext)
            .contains(context.packageName)
    } catch (_: Exception) {
        false
    }

    fun refreshNotificationAccess(context: Context) {
        _hasNotificationAccess.value = hasNotificationAccess(context)
    }

    fun isNotchExpanded(): Boolean = notchExpanded

    @Synchronized
    fun setNotchExpanded(expanded: Boolean) {
        notchExpanded = expanded
    }

    @Volatile
    internal var onMediaDismissed: (() -> Unit)? = null

    /**
     * Explicit user dismissal from the expanded Vinyl Card (only while paused).
     * Pausing alone never clears media; the session stays alive until removed, timed out or dismissed.
     */
    @Synchronized
    internal fun dismissMedia() {
        val handler = onMediaDismissed
        resetMedia()
        handler?.invoke()
    }

    @Synchronized
    internal fun updateMedia(transform: (MediaState) -> MediaState) {
        _mediaState.update(transform)
        rebuildItems()
    }

    @Synchronized
    internal fun resetMedia() {
        if (_mediaState.value == MediaState()) return
        _mediaState.value = MediaState()
        rebuildItems()
    }

    /** Evict transient notification thumbnails and album art on UI hide / low memory. */
    @Synchronized
    internal fun trimTransientBitmaps() {
        val media = _mediaState.value
        if (media.albumArt != null) {
            _mediaState.value = media.copy(albumArt = null)
        }
        var changed = false
        val iterator = notificationQueue.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.smallIcon != null) {
                entry.setValue(entry.value.copy(smallIcon = null))
                changed = true
            }
        }
        if (media.albumArt != null || changed) rebuildItems()
    }

    @Synchronized
    internal fun setNotifications(previews: List<NotificationPreview>) {
        val incoming = previews.filter { it.key !in dismissedNotificationKeys }
        val incomingKeys = incoming.mapTo(HashSet()) { it.key }
        val removedKeys = notificationQueue.keys.filter { it !in incomingKeys }
        for (key in removedKeys) {
            cancelExpiry(key)
            viewedNotificationKeys.remove(key)
        }
        notificationQueue.clear()
        for (preview in incoming) {
            notificationQueue[preview.key] = preview
            if (preview.key !in expiryRunnables && preview.key !in viewedNotificationKeys) {
                scheduleExpiry(preview.key)
            }
        }
        rebuildItems()
    }

    @Synchronized
    internal fun markNotificationPosted(key: String) {
        dismissedNotificationKeys.remove(key)
        viewedNotificationKeys.remove(key)
        scheduleExpiry(key)
        if (notificationQueue.containsKey(key)) rebuildItems()
    }

    @Synchronized
    internal fun markNotificationViewed(key: String) {
        if (!notificationQueue.containsKey(key)) return
        viewedNotificationKeys.add(key)
        cancelExpiry(key)
    }

    @Synchronized
    internal fun dismissNotification(key: String? = null) {
        val target = key ?: notificationQueue.keys.firstOrNull() ?: return
        dismissedNotificationKeys.add(target)
        viewedNotificationKeys.remove(target)
        cancelExpiry(target)
        notificationQueue.remove(target)
        rebuildItems()
    }

    @Synchronized
    internal fun onNotificationRemoved(key: String) {
        dismissedNotificationKeys.remove(key)
        viewedNotificationKeys.remove(key)
        cancelExpiry(key)
        notificationQueue.remove(key)
        rebuildItems()
    }

    @Synchronized
    private fun scheduleExpiry(key: String) {
        cancelExpiry(key)
        if (key in viewedNotificationKeys || key in dismissedNotificationKeys) return
        val runnable = Runnable {
            expiryRunnables.remove(key)
            dismissedNotificationKeys.add(key)
            if (notificationQueue.remove(key) != null) rebuildItems()
        }
        expiryRunnables[key] = runnable
        mainHandler.postDelayed(runnable, NOTIFICATION_TTL_MS)
    }

    @Synchronized
    private fun cancelExpiry(key: String) {
        expiryRunnables.remove(key)?.let { mainHandler.removeCallbacks(it) }
    }

    @Synchronized
    private fun rebuildItems() {
        val media = _mediaState.value
        val items = ArrayList<NotchItem>(MAX_NOTCH_ITEMS)
        if (media.isActive) {
            items.add(NotchItem.Media(media))
        }
        val notificationLimit = (MAX_NOTCH_ITEMS - items.size).coerceAtLeast(0)
        var added = 0
        for (preview in notificationQueue.values) {
            if (added >= notificationLimit) break
            if (preview.key in dismissedNotificationKeys) continue
            items.add(NotchItem.Notification(preview))
            added++
        }
        if (_notchItems.value != items) {
            _notchItems.value = items
        }
    }
}
