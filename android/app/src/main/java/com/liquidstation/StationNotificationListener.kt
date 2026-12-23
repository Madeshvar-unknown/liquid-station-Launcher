package com.liquidstation

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import androidx.compose.ui.graphics.ImageBitmap
import com.liquidstation.notch.NotificationPreview
import com.liquidstation.notch.NotchPreferences
import com.liquidstation.notch.NotchStateRepository
import com.liquidstation.notch.decodeAlbumArt
import com.liquidstation.notch.decodeSmallIcon
import com.liquidstation.notch.extractNotificationText
import com.liquidstation.notch.extractNotificationTitle
import com.liquidstation.notch.isUserRelevantNotification
import com.liquidstation.notch.resolveAppName
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StationNotificationListener : NotificationListenerService() {
    private data class StoredNotification(val preview: NotificationPreview, val seq: Long)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notificationExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "notch-notifications").apply { isDaemon = true }
    }
    private val notificationDispatcher = notificationExecutor.asCoroutineDispatcher()
    private val notificationScope = CoroutineScope(SupervisorJob() + notificationDispatcher)
    private val notificationSeq = AtomicLong(0L)
    private val appLabelCache = HashMap<String, String>()
    private val notifications = LinkedHashMap<String, StoredNotification>()

    @Volatile
    private var connected = false
    private var mediaSessionManager: MediaSessionManager? = null
    private var sessionsChangedListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private val activeControllers = LinkedHashSet<MediaController>()
    private var selectedController: MediaController? = null
    private var artJob: Job? = null
    private var artSourceRef: Bitmap? = null
    private var artImage: ImageBitmap? = null
    private var artTrackKey: String? = null
    private var artGeneration = 0L

    private val playPauseAction: () -> Unit = {
        mainHandler.post {
            val controller = selectedController
            if (controller != null) {
                try {
                    val controls = controller.transportControls
                    if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
                        controls.pause()
                    } else {
                        controls.play()
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private val skipNextAction: () -> Unit = {
        mainHandler.post {
            try {
                selectedController?.transportControls?.skipToNext()
            } catch (_: Exception) {
            }
        }
    }

    private val skipPreviousAction: () -> Unit = {
        mainHandler.post {
            try {
                selectedController?.transportControls?.skipToPrevious()
            } catch (_: Exception) {
            }
        }
    }

    private val seekToAction: (Long) -> Unit = { positionMs ->
        mainHandler.post {
            try {
                selectedController?.transportControls?.seekTo(positionMs.coerceAtLeast(0L))
            } catch (_: Exception) {
            }
        }
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refreshSelectedController()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refreshSelectedController()
        override fun onSessionDestroyed() = refreshSelectedController()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (connected) return
        connected = true
        NotchPreferences.init(this)
        setupMediaSessions()
        seedActiveNotifications()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        cleanupMediaSessions()
        notificationScope.launch {
            notifications.clear()
            NotchStateRepository.setNotifications(emptyList())
        }
    }

    override fun onDestroy() {
        cleanupMediaSessions()
        notificationScope.cancel()
        notificationDispatcher.close()
        notificationExecutor.shutdownNow()
        serviceScope.cancel()
        NotchStateRepository.setNotifications(emptyList())
        NotchStateRepository.resetMedia()
        super.onDestroy()
    }

    private fun setupMediaSessions() {
        try {
            val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
            val component = ComponentName(this, StationNotificationListener::class.java)
            val listener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
                updateActiveControllers(controllers.orEmpty())
            }
            manager.addOnActiveSessionsChangedListener(listener, component, mainHandler)
            mediaSessionManager = manager
            sessionsChangedListener = listener
            val sessions = try {
                manager.getActiveSessions(component)
            } catch (_: SecurityException) {
                emptyList()
            }
            updateActiveControllers(sessions)
        } catch (_: Exception) {
            NotchStateRepository.resetMedia()
        }
    }

    private fun updateActiveControllers(controllers: List<MediaController>) {
        if (!connected) return
        unregisterActiveControllers()
        for (controller in controllers) {
            try {
                controller.registerCallback(controllerCallback, mainHandler)
                activeControllers.add(controller)
            } catch (_: Exception) {
            }
        }
        refreshSelectedController()
    }

    private fun unregisterActiveControllers() {
        for (controller in activeControllers) {
            try {
                controller.unregisterCallback(controllerCallback)
            } catch (_: Exception) {
            }
        }
        activeControllers.clear()
    }

    private fun cleanupMediaSessions() {
        connected = false
        val listener = sessionsChangedListener
        val manager = mediaSessionManager
        if (listener != null && manager != null) {
            try {
                manager.removeOnActiveSessionsChangedListener(listener)
            } catch (_: Exception) {
            }
        }
        sessionsChangedListener = null
        mediaSessionManager = null
        unregisterActiveControllers()
        selectedController = null
        clearArt()
        NotchStateRepository.resetMedia()
    }

    private fun isClearedState(controller: MediaController): Boolean {
        val state = safePlaybackState(controller)?.state
        return state == PlaybackState.STATE_STOPPED ||
            state == PlaybackState.STATE_NONE ||
            state == PlaybackState.STATE_ERROR
    }

    private fun refreshSelectedController() {
        if (!connected) return
        // Any controller still present in getActiveSessions() stays alive (including paused).
        val live = activeControllers.filter { !isClearedState(it) }
        val best = live.maxByOrNull { controllerPriority(it) }
        if (best == null) {
            selectedController = null
            clearArt()
            NotchStateRepository.resetMedia()
            return
        }
        selectedController = best
        publishMediaState(best)
    }

    private fun controllerPriority(controller: MediaController): Int {
        val playbackState = safePlaybackState(controller)
        val metadata = safeMetadata(controller)
        val state = playbackState?.state
        val hasMetadata = extractTitle(metadata).isNotEmpty() || extractArtist(metadata).isNotEmpty()
        return when {
            state == PlaybackState.STATE_PLAYING -> 100
            state == PlaybackState.STATE_BUFFERING || state == PlaybackState.STATE_CONNECTING -> 60
            state == PlaybackState.STATE_PAUSED -> 40
            hasMetadata -> 30
            state != null && state != PlaybackState.STATE_NONE -> 10
            else -> 0
        }
    }

    private fun safeMetadata(controller: MediaController): MediaMetadata? = try {
        controller.metadata
    } catch (_: Exception) {
        null
    }

    private fun safePlaybackState(controller: MediaController): PlaybackState? = try {
        controller.playbackState
    } catch (_: Exception) {
        null
    }

    private fun publishMediaState(controller: MediaController) {
        val metadata = safeMetadata(controller)
        val playbackState = safePlaybackState(controller)
        val playbackStatus = playbackState?.state
        if (playbackStatus == PlaybackState.STATE_STOPPED ||
            playbackStatus == PlaybackState.STATE_NONE ||
            playbackStatus == PlaybackState.STATE_ERROR
        ) {
            if (selectedController === controller) {
                selectedController = null
                clearArt()
                NotchStateRepository.resetMedia()
            }
            return
        }
        val isPlaying = playbackStatus == PlaybackState.STATE_PLAYING
        val isBuffering = playbackStatus == PlaybackState.STATE_BUFFERING
        val title = extractTitle(metadata)
        val artist = extractArtist(metadata)
        val durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)
            ?.coerceAtLeast(0L) ?: 0L
        val positionMs = playbackState?.position?.coerceAtLeast(0L) ?: 0L
        val lastElapsedMs = playbackState?.lastPositionUpdateTime?.takeIf { it > 0L }
            ?: SystemClock.elapsedRealtime()
        val playbackSpeed = when {
            isPlaying -> playbackState?.playbackSpeed?.takeIf { it > 0f } ?: 1f
            isBuffering -> playbackState?.playbackSpeed?.coerceAtLeast(0f) ?: 0f
            else -> 0f
        }
        val token = try {
            controller.sessionToken.toString()
        } catch (_: Exception) {
            controller.hashCode().toString()
        }
        val trackKey = "$token::$title::$artist"
        val artSource = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        var currentArt: ImageBitmap? = null
        if (artSource == null) {
            if (artSourceRef != null || artImage != null) clearArt()
        } else if (artSource === artSourceRef && artTrackKey == trackKey) {
            currentArt = artImage
        } else {
            artSourceRef = artSource
            artTrackKey = trackKey
            artImage = null
            startArtDecode(artSource, controller, trackKey)
        }
        val packageName = try {
            controller.packageName
        } catch (_: Exception) {
            ""
        }
        NotchStateRepository.updateMedia { current ->
            val resolvedTitle = title.ifEmpty { current.title }
            val resolvedArtist = artist.ifEmpty { current.artist }
            val sameTrack = resolvedTitle == current.title && resolvedArtist == current.artist
            current.copy(
                isActive = true,
                isPlaying = isPlaying,
                title = resolvedTitle,
                artist = resolvedArtist,
                albumArt = currentArt ?: current.albumArt.takeIf { sameTrack },
                packageName = packageName.ifEmpty { current.packageName },
                durationMs = durationMs.takeIf { it > 0L } ?: current.durationMs,
                positionMs = positionMs,
                lastPositionUpdateElapsedMs = lastElapsedMs,
                playbackSpeed = playbackSpeed,
                playPause = playPauseAction,
                skipNext = skipNextAction,
                skipPrevious = skipPreviousAction,
                seekTo = seekToAction
            )
        }
    }

    private fun startArtDecode(source: Bitmap, controller: MediaController, trackKey: String) {
        artJob?.cancel()
        val generation = ++artGeneration
        artJob = serviceScope.launch {
            val image = withContext(Dispatchers.IO) { decodeAlbumArt(source) }
            if (generation != artGeneration) return@launch
            if (selectedController !== controller || artTrackKey != trackKey) return@launch
            artImage = image
            if (image != null) {
                NotchStateRepository.updateMedia { state -> state.copy(albumArt = image) }
            }
        }
    }

    private fun clearArt() {
        artJob?.cancel()
        artJob = null
        artGeneration++
        artSourceRef = null
        artImage = null
        artTrackKey = null
    }

    private fun extractTitle(metadata: MediaMetadata?): String {
        if (metadata == null) return ""
        return sequenceOf(
            metadata.description?.title?.toString(),
            metadata.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.toString(),
            metadata.getText(MediaMetadata.METADATA_KEY_TITLE)?.toString()
        ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
    }

    private fun extractArtist(metadata: MediaMetadata?): String {
        if (metadata == null) return ""
        return sequenceOf(
            metadata.description?.subtitle?.toString(),
            metadata.getText(MediaMetadata.METADATA_KEY_ARTIST)?.toString(),
            metadata.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.toString(),
            metadata.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)?.toString()
        ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: NotificationListenerService.RankingMap?) {
        val posted = sbn ?: return
        val ranking = Ranking()
        val importance = if (rankingMap != null && rankingMap.getRanking(posted.key, ranking)) {
            ranking.importance
        } else {
            null
        }
        val seq = notificationSeq.incrementAndGet()
        notificationScope.launch {
            handleNotificationPosted(posted, importance, seq)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: NotificationListenerService.RankingMap?) {
        val key = sbn?.key ?: return
        NotchStateRepository.onNotificationRemoved(key)
        notificationScope.launch {
            if (notifications.remove(key) != null) publishNotifications()
        }
    }

    private fun seedActiveNotifications() {
        notificationScope.launch {
            notifications.clear()
            val active = try {
                activeNotifications?.toList().orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
            active.sortedBy { it.postTime }.forEach { sbn ->
                val seq = notificationSeq.incrementAndGet()
                handleNotificationPosted(sbn, null, seq)
            }
            publishNotifications()
        }
    }

    private fun handleNotificationPosted(sbn: StatusBarNotification, importance: Int?, seq: Long) {
        NotchPreferences.init(this)
        val allowed = sbn.packageName in NotchPreferences.allowedPackages.value
        if (!allowed || !isUserRelevantNotification(sbn, packageName, importance)) {
            if (notifications.remove(sbn.key) != null) publishNotifications()
            return
        }
        val notification = sbn.notification ?: return
        val title = extractNotificationTitle(notification)
        val text = extractNotificationText(notification)
        if (title.isEmpty() && text.isEmpty()) return
        NotchStateRepository.markNotificationPosted(sbn.key)
        val preview = NotificationPreview(
            key = sbn.key,
            appName = resolveAppName(this, sbn.packageName, appLabelCache),
            title = title,
            text = text,
            smallIcon = decodeSmallIcon(this, notification),
            packageName = sbn.packageName,
            contentIntent = notification.contentIntent
        )
        notifications[sbn.key] = StoredNotification(preview, seq)
        publishNotifications()
    }

    private fun publishNotifications() {
        if (!connected) {
            NotchStateRepository.setNotifications(emptyList())
            return
        }
        val ordered = notifications.values
            .sortedByDescending { it.seq }
            .map { it.preview }
        NotchStateRepository.setNotifications(ordered)
    }
}
