package com.liquidstation.notch

import android.content.Context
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
    val smallIcon: ImageBitmap? = null
)

/**
 * Lightweight immutable state holder bridging [com.liquidstation.StationNotificationListener]
 * and the launcher UI. All state is exposed as read-only [StateFlow]s.
 */
object NotchStateRepository {
    private val _mediaState = MutableStateFlow(MediaState())
    val mediaState: StateFlow<MediaState> = _mediaState.asStateFlow()

    private val _notificationPreview = MutableStateFlow<NotificationPreview?>(null)
    val notificationPreview: StateFlow<NotificationPreview?> = _notificationPreview.asStateFlow()

    private val _hasNotificationAccess = MutableStateFlow(false)
    val hasNotificationAccess: StateFlow<Boolean> = _hasNotificationAccess.asStateFlow()

    fun hasNotificationAccess(context: Context): Boolean = try {
        NotificationManagerCompat.getEnabledListenerPackages(context.applicationContext)
            .contains(context.packageName)
    } catch (_: Exception) {
        false
    }

    fun refreshNotificationAccess(context: Context) {
        _hasNotificationAccess.value = hasNotificationAccess(context)
    }

    internal fun updateMedia(transform: (MediaState) -> MediaState) {
        _mediaState.update(transform)
    }

    internal fun resetMedia() {
        val current = _mediaState.value
        if (current == MediaState()) return
        _mediaState.value = MediaState()
    }

    internal fun setNotificationPreview(preview: NotificationPreview?) {
        _notificationPreview.value = preview
    }
}
