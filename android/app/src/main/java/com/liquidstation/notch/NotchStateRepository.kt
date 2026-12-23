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
    val playPause: () -> Unit = {},
    val skipNext: () -> Unit = {},
    val skipPrevious: () -> Unit = {}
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

/**
 * Lightweight immutable state holder bridging [com.liquidstation.StationNotificationListener]
 * and the launcher UI. All state is exposed as read-only [StateFlow]s.
 */
object NotchStateRepository {
    private const val PAUSE_GRACE_MS = 6_000L

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _mediaState = MutableStateFlow(MediaState())
    val mediaState: StateFlow<MediaState> = _mediaState.asStateFlow()

    private val _notificationPreview = MutableStateFlow<NotificationPreview?>(null)
    val notificationPreview: StateFlow<NotificationPreview?> = _notificationPreview.asStateFlow()

    private val _hasNotificationAccess = MutableStateFlow(false)
    val hasNotificationAccess: StateFlow<Boolean> = _hasNotificationAccess.asStateFlow()

    @Volatile
    private var notchExpanded = false
    private var pauseGraceRunnable: Runnable? = null
    private val dismissedNotificationKeys = HashSet<String>()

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

    fun setNotchExpanded(expanded: Boolean) {
        notchExpanded = expanded
        if (!expanded) {
            val current = _mediaState.value
            if (current.isActive && !current.isPlaying) {
                resetMedia()
            }
        }
    }

    internal fun cancelPauseGrace() {
        pauseGraceRunnable?.let { mainHandler.removeCallbacks(it) }
        pauseGraceRunnable = null
    }

    /**
     * Called when playback is paused/stopped or no active session is playing.
     * Collapsed card clears immediately; expanded Vinyl Card keeps a 6-second grace window.
     */
    internal fun onPausedPlayback() {
        val current = _mediaState.value
        if (!current.isActive || !notchExpanded) {
            resetMedia()
            return
        }
        if (current.isPlaying) {
            _mediaState.update { it.copy(isPlaying = false) }
        }
        if (pauseGraceRunnable == null) {
            val runnable = Runnable {
                pauseGraceRunnable = null
                resetMedia()
            }
            pauseGraceRunnable = runnable
            mainHandler.postDelayed(runnable, PAUSE_GRACE_MS)
        }
    }

    internal fun updateMedia(transform: (MediaState) -> MediaState) {
        _mediaState.update(transform)
    }

    internal fun resetMedia() {
        cancelPauseGrace()
        val current = _mediaState.value
        if (current == MediaState()) return
        _mediaState.value = MediaState()
    }

    internal fun setNotificationPreview(preview: NotificationPreview?) {
        if (preview != null && preview.key in dismissedNotificationKeys) return
        _notificationPreview.value = preview
    }

    internal fun markNotificationPosted(key: String) {
        dismissedNotificationKeys.remove(key)
    }

    internal fun dismissNotificationPreview(key: String? = null) {
        val target = key ?: _notificationPreview.value?.key ?: return
        dismissedNotificationKeys.add(target)
        if (_notificationPreview.value?.key == target) {
            _notificationPreview.value = null
        }
    }

    internal fun onNotificationRemoved(key: String) {
        dismissedNotificationKeys.remove(key)
        if (_notificationPreview.value?.key == key) {
            _notificationPreview.value = null
        }
    }
}
