package com.ataglance.widget.data.calendar

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.ataglance.widget.data.WidgetStateStore
import com.ataglance.widget.data.bluetooth.LibrePodsNotificationParser
import com.ataglance.widget.domain.MeetingLinkExtractor
import com.ataglance.widget.model.AirPodsBatteryStatus
import com.ataglance.widget.model.MediaPlaybackSnapshot
import com.ataglance.widget.model.OutlookNotificationAlert
import com.ataglance.widget.model.WatchAlertType
import com.ataglance.widget.model.WatchStatusAlert
import com.ataglance.widget.widget.AtAGlanceWidgetRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Mirrors:
 * 1. Outlook calendar reminder notifications (helpful under Intune/MDM calendar blocks)
 * 2. Pixel Watch "fully charged" notifications ("Put it back on" ADHD reminder)
 * 3. LibrePods live AirPods battery & noise control notifications
 * 4. YouTube Music real-time "Now Playing" state via MediaSessionManager + media notification fallback
 */
class OutlookNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var mediaSessionManager: MediaSessionManager? = null
    private var activeYtMusicController: MediaController? = null
    private var lastSavedMediaKey: String? = null
    private var lastSavedAirPodsKey: String? = null

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            syncYouTubeMusicSession(controllers.orEmpty())
        }

    private val ytMusicCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            publishControllerState(activeYtMusicController)
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            publishControllerState(activeYtMusicController)
        }

        override fun onSessionDestroyed() {
            detachYtMusicController()
            persistMediaIfChanged(null)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        attachMediaSessionListener()
        scanActiveNotifications()
    }

    override fun onListenerDisconnected() {
        detachMediaSessionListener()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        when (notification.packageName) {
            OUTLOOK_PACKAGE -> handleOutlookNotification(notification)
            in PIXEL_WATCH_PACKAGES -> handlePixelWatchNotification(notification)
            LIBREPODS_PACKAGE -> handleLibrePodsNotification(notification)
            YOUTUBE_MUSIC_PACKAGE -> handleYouTubeMusicNotification(notification)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        when (notification.packageName) {
            OUTLOOK_PACKAGE -> {
                scope.launch {
                    val store = WidgetStateStore(applicationContext)
                    val current = store.getSnapshot().activeOutlookNotification
                    if (current != null && current.key == notification.key) {
                        store.saveOutlookNotification(null)
                        AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
                    }
                }
            }
            in PIXEL_WATCH_PACKAGES -> {
                scope.launch {
                    val store = WidgetStateStore(applicationContext)
                    val current = store.getSnapshot().watchAlert
                    if (current?.type == WatchAlertType.CHARGED_PUT_BACK_ON &&
                        (current.notificationKey.isBlank() || current.notificationKey == notification.key)
                    ) {
                        store.saveWatchAlert(null)
                        AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
                    }
                }
            }
            LIBREPODS_PACKAGE -> {
                scope.launch {
                    val store = WidgetStateStore(applicationContext)
                    val current = store.getSnapshot().airPodsStatus
                    if (current != null &&
                        (current.notificationKey.isBlank() || current.notificationKey == notification.key)
                    ) {
                        lastSavedAirPodsKey = null
                        store.saveAirPodsStatus(null)
                        AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
                    }
                }
            }
            YOUTUBE_MUSIC_PACKAGE -> {
                refreshActiveMediaSessions()
                val controller = activeYtMusicController
                if (controller == null || !isPlayingState(controller.playbackState)) {
                    persistMediaIfChanged(null)
                }
            }
        }
    }

    private fun scanActiveNotifications() {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        for (sbn in active) {
            when (sbn.packageName) {
                LIBREPODS_PACKAGE -> handleLibrePodsNotification(sbn)
                YOUTUBE_MUSIC_PACKAGE -> handleYouTubeMusicNotification(sbn)
            }
        }
    }

    private fun attachMediaSessionListener() {
        val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        mediaSessionManager = manager
        val component = ComponentName(this, OutlookNotificationListener::class.java)
        runCatching {
            manager.addOnActiveSessionsChangedListener(sessionsChangedListener, component, mainHandler)
            syncYouTubeMusicSession(manager.getActiveSessions(component))
        }
    }

    private fun refreshActiveMediaSessions() {
        val manager = mediaSessionManager ?: return
        val component = ComponentName(this, OutlookNotificationListener::class.java)
        runCatching {
            syncYouTubeMusicSession(manager.getActiveSessions(component))
        }
    }

    private fun detachMediaSessionListener() {
        detachYtMusicController()
        runCatching {
            mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        }
        mediaSessionManager = null
    }

    private fun detachYtMusicController() {
        runCatching {
            activeYtMusicController?.unregisterCallback(ytMusicCallback)
        }
        activeYtMusicController = null
    }

    private fun syncYouTubeMusicSession(controllers: List<MediaController>) {
        val ytController = controllers.firstOrNull { it.packageName == YOUTUBE_MUSIC_PACKAGE }
        if (ytController == null) {
            detachYtMusicController()
            persistMediaIfChanged(null)
            return
        }

        if (activeYtMusicController?.sessionToken != ytController.sessionToken) {
            detachYtMusicController()
            activeYtMusicController = ytController
            runCatching {
                ytController.registerCallback(ytMusicCallback, mainHandler)
            }
        }
        publishControllerState(ytController)
    }

    private fun publishControllerState(controller: MediaController?) {
        if (controller == null || !isPlayingState(controller.playbackState)) {
            persistMediaIfChanged(null)
            return
        }
        val metadata = controller.metadata
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.trim().orEmpty()

        if (title.isBlank()) {
            persistMediaIfChanged(null)
            return
        }

        persistMediaIfChanged(
            MediaPlaybackSnapshot(
                packageName = YOUTUBE_MUSIC_PACKAGE,
                title = title,
                artist = artist,
                isPlaying = true,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    private fun isPlayingState(state: PlaybackState?): Boolean {
        val code = state?.state ?: return false
        return code == PlaybackState.STATE_PLAYING || code == PlaybackState.STATE_BUFFERING
    }

    private fun handleYouTubeMusicNotification(notification: StatusBarNotification) {
        // Prefer MediaSessionManager when available so play/pause state is exact
        refreshActiveMediaSessions()
        if (activeYtMusicController != null) return

        // Fallback: parse media-style notification if MediaSession wasn't bound yet
        val extras = notification.notification.extras ?: return
        val hasMediaSession = extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
        if (!hasMediaSession) return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val artist = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank()) return

        persistMediaIfChanged(
            MediaPlaybackSnapshot(
                packageName = YOUTUBE_MUSIC_PACKAGE,
                title = title,
                artist = artist,
                isPlaying = true,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    private fun persistMediaIfChanged(media: MediaPlaybackSnapshot?) {
        val key = media?.let { "${it.packageName}|${it.title}|${it.artist}|${it.isPlaying}" }
        if (key == lastSavedMediaKey) return
        lastSavedMediaKey = key

        scope.launch {
            val store = WidgetStateStore(applicationContext)
            store.saveActiveMedia(media)
            AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
        }
    }

    private fun handleLibrePodsNotification(notification: StatusBarNotification) {
        val extras = notification.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
            .orEmpty()

        val parsed: AirPodsBatteryStatus? = LibrePodsNotificationParser.parse(
            title = title,
            text = text,
            bigText = bigText,
            subText = subText,
            lines = lines,
            notificationKey = notification.key,
            nowEpochMs = notification.postTime.takeIf { it > 0 } ?: System.currentTimeMillis()
        )

        val dedupeKey = parsed?.let {
            "${it.deviceName}|${it.leftPercent}|${it.rightPercent}|${it.casePercent}|${it.combinedPercent}|${it.noiseControlMode}"
        }
        if (dedupeKey == lastSavedAirPodsKey) return
        lastSavedAirPodsKey = dedupeKey

        scope.launch {
            val store = WidgetStateStore(applicationContext)
            store.saveAirPodsStatus(parsed)
            AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
        }
    }

    private fun handleOutlookNotification(notification: StatusBarNotification) {
        val extras = notification.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank()) return

        val channelId = notification.notification.channelId.orEmpty().lowercase()
        val combined = "$channelId $title $text $bigText".lowercase()
        val looksLikeCalendar =
            channelId.contains("calendar") ||
                channelId.contains("event") ||
                channelId.contains("reminder") ||
                combined.contains("in 15 min") ||
                combined.contains("in 10 min") ||
                combined.contains("in 5 min") ||
                combined.contains("starting now") ||
                combined.contains("join") ||
                MeetingLinkExtractor.extract(text, bigText) != null

        if (!looksLikeCalendar) return

        val alert = OutlookNotificationAlert(
            key = notification.key,
            title = title,
            subtitle = text,
            joinUrl = MeetingLinkExtractor.extract(text, bigText),
            postedAtEpochMs = notification.postTime.takeIf { it > 0 } ?: System.currentTimeMillis()
        )

        scope.launch {
            val store = WidgetStateStore(applicationContext)
            store.saveOutlookNotification(alert)
            AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
        }
    }

    private fun handlePixelWatchNotification(notification: StatusBarNotification) {
        val extras = notification.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val combined = "$title $text".lowercase()

        val looksCharged =
            combined.contains("fully charged") ||
                combined.contains("100%") ||
                combined.contains("charging complete") ||
                (combined.contains("charged") && combined.contains("watch"))

        if (!looksCharged) return

        val alert = WatchStatusAlert(
            type = WatchAlertType.CHARGED_PUT_BACK_ON,
            deviceName = "Pixel Watch",
            message = "Watch 100% · Put it back on",
            postedAtEpochMs = notification.postTime.takeIf { it > 0 } ?: System.currentTimeMillis(),
            notificationKey = notification.key
        )

        scope.launch {
            val store = WidgetStateStore(applicationContext)
            store.saveWatchAlert(alert)
            AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
        }
    }

    override fun onDestroy() {
        detachMediaSessionListener()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val OUTLOOK_PACKAGE = "com.microsoft.office.outlook"
        const val LIBREPODS_PACKAGE = "me.kavishdevar.librepods"
        const val YOUTUBE_MUSIC_PACKAGE = "com.google.android.apps.youtube.music"
        val PIXEL_WATCH_PACKAGES = setOf(
            "com.google.android.apps.wear.companion",
            "com.google.android.wearable.app"
        )
    }
}
