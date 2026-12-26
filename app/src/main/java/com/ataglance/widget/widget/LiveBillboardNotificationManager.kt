package com.ataglance.widget.widget

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.ataglance.widget.R
import com.ataglance.widget.domain.SleepCardFormatter
import com.ataglance.widget.domain.StepFormatter
import com.ataglance.widget.domain.TaskSummaryCalculator
import com.ataglance.widget.domain.WidgetPriorityEngine
import com.ataglance.widget.model.BluetoothDeviceKind
import com.ataglance.widget.model.ContextCard
import com.ataglance.widget.model.ContextIconType
import com.ataglance.widget.model.TaskCounts
import com.ataglance.widget.model.WidgetSettings
import com.ataglance.widget.model.WidgetSnapshot
import com.ataglance.widget.ui.MainActivity
import com.ataglance.widget.util.WeatherLauncher
import com.ataglance.widget.util.WidgetAppLaunchers
import java.time.LocalDate

/**
 * Publishes an Android 16/17 Live Update promoted ongoing notification so the active
 * "right now" billboard surfaces on Pixel's Always-On Display (AOD), Lock Screen,
 * and Status Bar chip — completely silent (no sound or vibration).
 */
object LiveBillboardNotificationManager {

    private const val CHANNEL_ID = "at_a_glance_live_billboard"
    private const val NOTIFICATION_ID = 4107
    private const val REQ_LIVE_TAP = 210
    private const val REQ_LIVE_JOIN = 211
    private const val ACTION_MANAGE_APP_PROMOTED_NOTIFICATIONS =
        "android.settings.MANAGE_APP_PROMOTED_NOTIFICATIONS"
    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun canPostPromotedNotifications(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= 36) {
            val reflected = runCatching {
                val method = NotificationManager::class.java.getMethod("canPostPromotedNotifications")
                method.invoke(manager) as? Boolean
            }.getOrNull()
            if (reflected != null) return reflected
        }
        return hasNotificationPermission(context)
    }

    fun buildLiveUpdatesSettingsIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= 36) {
            val promotedIntent = Intent(ACTION_MANAGE_APP_PROMOTED_NOTIFICATIONS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            if (promotedIntent.resolveActivity(context.packageManager) != null) {
                return promotedIntent
            }
        }
        return Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    }

    @SuppressLint("MissingPermission")
    fun sync(
        context: Context,
        settings: WidgetSettings,
        snapshot: WidgetSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        today: LocalDate = LocalDate.now()
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        if (!settings.liveUpdatesEnabled || !hasNotificationPermission(context)) {
            manager.cancel(NOTIFICATION_ID)
            return
        }

        ensureChannel(manager)

        val cards = WidgetPriorityEngine.buildRightNowBillboardCards(snapshot, settings, nowEpochMs)
        val topCard = cards.firstOrNull()
        val counts = TaskSummaryCalculator.compute(snapshot.tasks, today)

        val weather = snapshot.weather
        val weatherShort = weather?.let { "${it.displayTemp(settings.useFahrenheit)} ${it.conditionText}" }
        val title = when {
            topCard != null && topCard.id != "empty_default" -> topCard.text
            weatherShort != null -> weatherShort
            counts.hasAlert -> TaskSummaryCalculator.formatCompactNagLabel(counts)
            else -> {
                manager.cancel(NOTIFICATION_ID)
                return
            }
        }

        val secondaryParts = mutableListOf<String>()
        if (weatherShort != null && topCard?.id != "weather_calm") {
            secondaryParts += weatherShort
        }
        if (cards.size > 1) {
            secondaryParts += cards[1].text
        }
        if (counts.hasAlert) {
            secondaryParts += TaskSummaryCalculator.formatCompactNagLabel(counts)
        }

        val telemetryParts = mutableListOf<String>()
        snapshot.bluetoothDevices
            .firstOrNull { it.kind == BluetoothDeviceKind.WATCH && it.batteryPercent in 0..100 }
            ?.let { telemetryParts += "Watch ${it.batteryPercent}%" }
        snapshot.airPodsStatus?.displayPercent?.let { telemetryParts += "AirPods $it%" }
        if (settings.showMorningSleepCard) {
            snapshot.sleepSummary
                ?.takeIf { SleepCardFormatter.isFreshForStatChip(it, nowEpochMs) }
                ?.let { telemetryParts += "Sleep ${SleepCardFormatter.formatCompactChip(it)}" }
        }
        if (settings.showStepsCard) {
            snapshot.stepProgress?.let { telemetryParts += "${StepFormatter.formatCompact(it.stepsToday)} steps" }
        }

        val compactSummary = secondaryParts.joinToString(" · ").ifBlank {
            telemetryParts.joinToString(" · ")
        }
        val expandedLines = buildList {
            if (secondaryParts.isNotEmpty()) add(secondaryParts.joinToString(" · "))
            if (cards.size > 2) add(cards[2].text)
            if (telemetryParts.isNotEmpty()) add(telemetryParts.joinToString(" · "))
        }.joinToString("\n")

        val topIconType = topCard?.let { WidgetPriorityEngine.resolveIconType(it) } ?: ContextIconType.WEATHER
        val smallIconRes = resolveMonochromeSmallIcon(topIconType)
        val shortChipText = resolveShortChipText(topCard, topIconType, snapshot, settings, counts)

        val contentIntent = PendingIntent.getActivity(
            context,
            REQ_LIVE_TAP,
            resolveTapIntent(context, topIconType, snapshot, settings),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(smallIconRes)
            .setContentTitle(title)
            .setContentText(compactSummary.ifBlank { null })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setColorized(false)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(contentIntent)

        if (expandedLines.isNotBlank()) {
            builder.setStyle(Notification.BigTextStyle().bigText(expandedLines))
        }

        val actionLabel = topCard?.actionLabel
        val actionUrl = topCard?.actionUrl
        if (!actionLabel.isNullOrBlank() && !actionUrl.isNullOrBlank()) {
            val joinIntent = Intent(Intent.ACTION_VIEW, Uri.parse(actionUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val joinPendingIntent = PendingIntent.getActivity(
                context,
                REQ_LIVE_JOIN,
                joinIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                Notification.Action.Builder(null, actionLabel, joinPendingIntent).build()
            )
        }

        // Request Android 16/17 Live Update promotion (AOD, Lock Screen, Status Bar chip)
        builder.extras.putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
        if (Build.VERSION.SDK_INT >= 36) {
            runCatching {
                Notification.Builder::class.java
                    .getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                    .invoke(builder, true)
            }
            if (!shortChipText.isNullOrBlank()) {
                runCatching {
                    Notification.Builder::class.java
                        .getMethod("setShortCriticalText", String::class.java)
                        .invoke(builder, shortChipText)
                }
            }
        }

        runCatching {
            manager.notify(NOTIFICATION_ID, builder.build())
        }
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Live Billboard (AOD & Lock Screen)",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Silent right-now billboard for Always-On Display, Lock Screen, and Status Bar Live Updates"
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    private fun resolveShortChipText(
        topCard: ContextCard?,
        iconType: ContextIconType,
        snapshot: WidgetSnapshot,
        settings: WidgetSettings,
        counts: TaskCounts
    ): String? {
        return when {
            iconType == ContextIconType.CALENDAR && topCard != null -> {
                Regex("""in\s+(\d+m)""").find(topCard.text)?.groupValues?.getOrNull(1)
                    ?: if (topCard.text.contains("Now", ignoreCase = true)) "Now" else "Meet"
            }
            iconType == ContextIconType.RAIN -> "Rain"
            iconType == ContextIconType.MUSIC -> "Music"
            iconType == ContextIconType.EARBUDS -> {
                snapshot.airPodsStatus?.displayPercent?.let { "$it%" } ?: "Pods"
            }
            iconType == ContextIconType.BATTERY_LOW -> "Watch!"
            counts.overdue > 0 -> "${counts.overdue} late"
            else -> snapshot.weather?.displayTemp(settings.useFahrenheit)
        }
    }

    private fun resolveMonochromeSmallIcon(iconType: ContextIconType): Int = when (iconType) {
        ContextIconType.CALENDAR -> R.drawable.ic_calendar_event
        ContextIconType.NOTIFICATION -> R.drawable.ic_bell
        ContextIconType.WATCH -> R.drawable.ic_watch
        ContextIconType.BATTERY_LOW -> R.drawable.ic_battery_low
        ContextIconType.SLEEP -> R.drawable.ic_sleep_moon
        ContextIconType.ALERT -> R.drawable.ic_alert_badge
        ContextIconType.EARBUDS -> R.drawable.ic_earbuds
        ContextIconType.STEPS -> R.drawable.ic_steps
        ContextIconType.MUSIC -> R.drawable.ic_music_note
        else -> R.drawable.ic_bell
    }

    private fun resolveTapIntent(
        context: Context,
        iconType: ContextIconType,
        snapshot: WidgetSnapshot,
        settings: WidgetSettings
    ): Intent {
        val preferLibrePods = snapshot.airPodsStatus != null ||
            snapshot.bluetoothDevices.any {
                it.kind == BluetoothDeviceKind.AUDIO && it.deviceName.contains("pod", ignoreCase = true)
            }
        return when (iconType) {
            ContextIconType.CALENDAR, ContextIconType.NOTIFICATION ->
                WidgetAppLaunchers.buildCalendarIntent(context, preferOutlook = settings.outlookOnlyCalendarFilter)
            ContextIconType.RAIN, ContextIconType.WEATHER ->
                WeatherLauncher.buildLaunchIntent(context)
            ContextIconType.SLEEP, ContextIconType.ALERT, ContextIconType.STEPS ->
                WidgetAppLaunchers.buildHealthIntent(context)
            ContextIconType.WATCH, ContextIconType.BATTERY_LOW ->
                WidgetAppLaunchers.buildWatchIntent(context)
            ContextIconType.EARBUDS ->
                WidgetAppLaunchers.buildAudioDeviceIntent(context, preferLibrePods = preferLibrePods)
            ContextIconType.MUSIC ->
                WidgetAppLaunchers.buildYouTubeMusicIntent(context)
            ContextIconType.SPARKLE ->
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
        }
    }
}
