package com.liquidstation

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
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
import com.liquidstation.notch.TEXT_MAX_CHARS
import com.liquidstation.notch.TITLE_MAX_CHARS
import com.liquidstation.notch.decodeAlbumArt
import com.liquidstation.notch.decodeSmallIcon
import com.liquidstation.notch.extractNotificationText
import com.liquidstation.notch.extractNotificationTitle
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

    private data class NotificationSnapshot(
        val key: String,
        val packageName: String,
        val title: String,
        val text: String,
        val contentIntent: PendingIntent?,
        val smallIcon: Icon?,
        val importance: Int?,
        val seq: Long
    )

    private companion object {
        const val COALESCE_MS = 250L
        const val MAX_QUEUE_ITEMS = 6
        const val PAUSED_TIMEOUT_MS = 10 * 60 * 1000L
    }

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
    private val pendingDebounces = LinkedHashMap<String, Runnable>()

    @Volatile
    private var connected = false
    private var mediaSessionManager: MediaSessionManager? = null
    private var sessionsChangedListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private val activeControllers = LinkedHashSet<MediaController>()
    private var selectedController: MediaController? = null
    private var artJob: Job? = null
    private var artImage: ImageBitmap? = null
    private var artTrackKey: String? = null
    private var artGeneration = 0L
    private val ignoredControllerTokens = HashSet<String>()
    private var pausedTokenKey: String? = null
    private var pausedTrackKey: String? = null
    private var pausedSinceElapsedMs = 0L
    private val pauseTimeoutRunnable = Runnable { onPausedTimeout() }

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

    override fun onCreate() {
        super.onCreate()
        NotchPreferences.init(this)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (connected) return
        connected = true
        NotchPreferences.init(this)
        NotchStateRepository.onMediaDismissed = {
            mainHandler.post {
                selectedController?.let { ignoredControllerTokens.add(controllerTokenKey(it)) }
                clearSelectedMedia()
            }
        }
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
        for (runnable in pendingDebounces.values) mainHandler.removeCallbacks(runnable)
        pendingDebounces.clear()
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
        val presentTokens = controllers.mapTo(HashSet()) { controllerTokenKey(it) }
        ignoredControllerTokens.retainAll(presentTokens)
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
        NotchStateRepository.onMediaDismissed = null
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
        ignoredControllerTokens.clear()
        clearSelectedMedia()
    }

    private fun controllerTokenKey(controller: MediaController): String = try {
        controller.sessionToken.toString()
    } catch (_: Exception) {
        controller.hashCode().toString()
    }

    private fun isClearedState(controller: MediaController): Boolean {
        val state = safePlaybackState(controller)?.state
        return state == null ||
            state == PlaybackState.STATE_STOPPED ||
            state == PlaybackState.STATE_NONE ||
            state == PlaybackState.STATE_ERROR
    }

    private fun clearPausedTimer() {
        mainHandler.removeCallbacks(pauseTimeoutRunnable)
        pausedTokenKey = null
        pausedTrackKey = null
        pausedSinceElapsedMs = 0L
    }

    private fun clearSelectedMedia() {
        selectedController = null
        clearPausedTimer()
        clearArt()
        NotchStateRepository.resetMedia()
    }

    private fun schedulePauseTimeout() {
        mainHandler.removeCallbacks(pauseTimeoutRunnable)
        val elapsed = SystemClock.elapsedRealtime() - pausedSinceElapsedMs
        val remaining = (PAUSED_TIMEOUT_MS - elapsed).coerceAtLeast(0L)
        mainHandler.postDelayed(pauseTimeoutRunnable, remaining)
    }

    private fun onPausedTimeout() {
        if (!connected) return
        val controller = selectedController ?: return
        val token = controllerTokenKey(controller)
        if (token != pausedTokenKey) return
        if (safePlaybackState(controller)?.state != PlaybackState.STATE_PAUSED) return
        if (SystemClock.elapsedRealtime() - pausedSinceElapsedMs < PAUSED_TIMEOUT_MS) {
            schedulePauseTimeout()
            return
        }
        ignoredControllerTokens.add(token)
        clearSelectedMedia()
    }

    private fun refreshSelectedController() {
        if (!connected) return
        for (controller in activeControllers) {
            val state = safePlaybackState(controller)?.state
            if (state == PlaybackState.STATE_PLAYING ||
                state == PlaybackState.STATE_BUFFERING ||
                state == PlaybackState.STATE_CONNECTING
            ) {
                ignoredControllerTokens.remove(controllerTokenKey(controller))
            }
        }
        val live = activeControllers.filter {
            !isClearedState(it) && controllerTokenKey(it) !in ignoredControllerTokens
        }
        val best = live.maxByOrNull { controllerPriority(it) }
        if (best == null) {
            clearSelectedMedia()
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
        if (playbackStatus == null ||
            playbackStatus == PlaybackState.STATE_STOPPED ||
            playbackStatus == PlaybackState.STATE_NONE ||
            playbackStatus == PlaybackState.STATE_ERROR
        ) {
            if (selectedController === controller) clearSelectedMedia()
            return
        }
        val title = extractTitle(metadata)
        if (title.isBlank()) {
            if (selectedController === controller) clearSelectedMedia()
            return
        }
        val isPlaying = playbackStatus == PlaybackState.STATE_PLAYING
        val isBuffering = playbackStatus == PlaybackState.STATE_BUFFERING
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
        val token = controllerTokenKey(controller)
        val trackKey = "$token::$title::$artist"
        val artSource = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        var currentArt: ImageBitmap? = null
        if (artSource == null) {
            if (artImage != null || artTrackKey != null || artJob != null) clearArt()
        } else if (artTrackKey == trackKey) {
            currentArt = artImage
        } else {
            clearArt()
            artTrackKey = trackKey
            currentArt = null
            startArtDecode(artSource, controller, trackKey)
        }
        val packageName = try {
            controller.packageName
        } catch (_: Exception) {
            ""
        }
        if (playbackStatus == PlaybackState.STATE_PAUSED) {
            if (pausedTokenKey != token || pausedTrackKey != trackKey || pausedSinceElapsedMs == 0L) {
                pausedTokenKey = token
                pausedTrackKey = trackKey
                pausedSinceElapsedMs = SystemClock.elapsedRealtime()
            }
            schedulePauseTimeout()
        } else {
            clearPausedTimer()
        }
        NotchStateRepository.updateMedia { current ->
            val sameTrack = title == current.title && artist == current.artist
            current.copy(
                isActive = true,
                isPlaying = isPlaying,
                title = title,
                artist = artist,
                albumArt = currentArt
                    ?: if (sameTrack && current.packageName == packageName) current.albumArt else null,
                packageName = packageName,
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

    private fun isBlockedNotification(notification: Notification): Boolean {        val flags = notification.flags
        if (flags and Notification.FLAG_GROUP_SUMMARY != 0) return true
        if (flags and Notification.FLAG_ONGOING_EVENT != 0) return true
        return when (notification.category) {
            Notification.CATEGORY_TRANSPORT,
            Notification.CATEGORY_CALL,
            Notification.CATEGORY_NAVIGATION,
            Notification.CATEGORY_PROGRESS -> true
            else -> false
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: NotificationListenerService.RankingMap?) {
        val posted = sbn ?: return
        val pkg = posted.packageName ?: return
        // Line-1 O(1) allowlist funnel: drop before touching extras or launching coroutines.
        if (pkg !in NotchPreferences.allowedPackages.value) return
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return
        val notification = posted.notification ?: return
        if (isBlockedNotification(notification)) return
        val extras = notification.extras
        if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return
        val ranking = Ranking()
        val importance = if (rankingMap != null && rankingMap.getRanking(posted.key, ranking)) {
            ranking.importance
        } else {
            null
        }
        if (importance != null && importance <= android.app.NotificationManager.IMPORTANCE_LOW) return
        val title = extractNotificationTitle(notification).take(TITLE_MAX_CHARS)
        val text = extractNotificationText(notification).take(TEXT_MAX_CHARS)
        if (title.isEmpty() && text.isEmpty()) return
        // Copy only truncated primitives + PendingIntent/Icon; never retain sbn/Notification.
        val snapshot = NotificationSnapshot(
            key = posted.key,
            packageName = pkg,
            title = title,
            text = text,
            contentIntent = notification.contentIntent,
            smallIcon = notification.smallIcon,
            importance = importance,
            seq = notificationSeq.incrementAndGet()
        )
        scheduleCoalesced(snapshot)
    }

    private fun scheduleCoalesced(snapshot: NotificationSnapshot) {
        pendingDebounces.remove(snapshot.key)?.let { mainHandler.removeCallbacks(it) }
        while (pendingDebounces.size >= MAX_QUEUE_ITEMS) {
            val oldestKey = pendingDebounces.keys.first()
            pendingDebounces.remove(oldestKey)?.let { mainHandler.removeCallbacks(it) }
        }
        val runnable = Runnable {
            pendingDebounces.remove(snapshot.key)
            notificationScope.launch { handleNotificationPosted(snapshot) }
        }
        pendingDebounces[snapshot.key] = runnable
        mainHandler.postDelayed(runnable, COALESCE_MS)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: NotificationListenerService.RankingMap?) {
        val key = sbn?.key ?: return
        val removedPackage = sbn.packageName
        pendingDebounces.remove(key)?.let { mainHandler.removeCallbacks(it) }
        NotchStateRepository.onNotificationRemoved(key)
        if (removedPackage != null) {
            mainHandler.post {
                val controller = selectedController
                if (controller != null) {
                    val pkg = try {
                        controller.packageName
                    } catch (_: Exception) {
                        ""
                    }
                    val state = safePlaybackState(controller)?.state
                    if (pkg == removedPackage && state != PlaybackState.STATE_PLAYING) {
                        ignoredControllerTokens.add(controllerTokenKey(controller))
                        clearSelectedMedia()
                    }
                }
            }
        }
        notificationScope.launch {
            if (notifications.remove(key) != null) publishNotifications()
        }
    }

    private fun seedActiveNotifications() {
        val active = try {
            activeNotifications?.sortedBy { it.postTime }.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        notificationScope.launch {
            notifications.clear()
            publishNotifications()
        }
        for (sbn in active) {
            val pkg = sbn.packageName ?: continue
            if (pkg !in NotchPreferences.allowedPackages.value) continue
            if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") continue
            val notification = sbn.notification ?: continue
            if (isBlockedNotification(notification)) continue
            if (notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) continue
            val title = extractNotificationTitle(notification).take(TITLE_MAX_CHARS)
            val text = extractNotificationText(notification).take(TEXT_MAX_CHARS)
            if (title.isEmpty() && text.isEmpty()) continue
            val snapshot = NotificationSnapshot(
                key = sbn.key,
                packageName = pkg,
                title = title,
                text = text,
                contentIntent = notification.contentIntent,
                smallIcon = notification.smallIcon,
                importance = null,
                seq = notificationSeq.incrementAndGet()
            )
            notificationScope.launch { handleNotificationPosted(snapshot) }
        }
    }

    private fun handleNotificationPosted(snapshot: NotificationSnapshot) {
        val smallIcon = decodeSmallIcon(this, snapshot.smallIcon)
        val preview = NotificationPreview(
            key = snapshot.key,
            appName = resolveAppName(this, snapshot.packageName, appLabelCache),
            title = snapshot.title,
            text = snapshot.text,
            smallIcon = smallIcon,
            packageName = snapshot.packageName,
            contentIntent = snapshot.contentIntent
        )
        NotchStateRepository.markNotificationPosted(snapshot.key)
        notifications.remove(snapshot.key)
        notifications[snapshot.key] = StoredNotification(preview, snapshot.seq)
        while (notifications.size > MAX_QUEUE_ITEMS) {
            val oldestKey = notifications.keys.first()
            notifications.remove(oldestKey)
        }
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
