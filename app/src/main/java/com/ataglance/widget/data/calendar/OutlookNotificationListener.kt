package com.ataglance.widget.data.calendar

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.ataglance.widget.data.WidgetStateStore
import com.ataglance.widget.domain.MeetingLinkExtractor
import com.ataglance.widget.model.OutlookNotificationAlert
import com.ataglance.widget.widget.AtAGlanceWidgetRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Mirrors Outlook calendar reminder notifications directly into the widget.
 * Particularly valuable when corporate Intune/MDM blocks Outlook from syncing to CalendarContract.
 */
class OutlookNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        if (notification.packageName != OUTLOOK_PACKAGE) return

        val extras = notification.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank()) return

        // Heuristic filter to prioritize calendar reminders over general email alerts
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

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        if (notification.packageName != OUTLOOK_PACKAGE) return

        scope.launch {
            val store = WidgetStateStore(applicationContext)
            val current = store.getSnapshot().activeOutlookNotification
            if (current != null && current.key == notification.key) {
                store.saveOutlookNotification(null)
                AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val OUTLOOK_PACKAGE = "com.microsoft.office.outlook"
    }
}
