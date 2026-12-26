package com.ataglance.widget.domain

import com.ataglance.widget.model.BluetoothDeviceKind
import com.ataglance.widget.model.ContextCard
import com.ataglance.widget.model.ContextIconType
import com.ataglance.widget.model.SleepQualitySummary
import com.ataglance.widget.model.TaskCounts
import com.ataglance.widget.model.TaskItem
import com.ataglance.widget.model.WatchAlertType
import com.ataglance.widget.model.WidgetSettings
import com.ataglance.widget.model.WidgetSnapshot
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

object MeetingLinkExtractor {
    private val meetingUrlRegex = Regex(
        """https?://[^\s<>"'\)\]]*(teams\.microsoft\.com|teams\.live\.com|zoom\.us|meet\.google\.com|webex\.com)[^\s<>"'\)\]]*""",
        RegexOption.IGNORE_CASE
    )

    fun extract(vararg texts: String?): String? {
        for (text in texts) {
            if (text.isNullOrBlank()) continue
            val match = meetingUrlRegex.find(text)
            if (match != null) {
                return match.value.trimEnd('.', ',', ';', ')')
            }
        }
        return null
    }
}

object TaskSummaryCalculator {
    fun compute(tasks: List<TaskItem>, today: LocalDate): TaskCounts {
        var overdue = 0
        var dueToday = 0
        var upcoming = 0
        var inbox = 0

        for (task in tasks) {
            if (task.completed) continue
            if (task.isInboxDump) {
                inbox++
                continue
            }
            if (task.dueDateIso.isBlank()) {
                upcoming++
                continue
            }
            val parsed = runCatching { LocalDate.parse(task.dueDateIso.take(10)) }.getOrNull()
            when {
                parsed == null -> upcoming++
                parsed.isBefore(today) -> overdue++
                parsed.isEqual(today) -> dueToday++
                else -> upcoming++
            }
        }
        return TaskCounts(overdue = overdue, dueToday = dueToday, upcoming = upcoming, inbox = inbox)
    }

    fun isOverdue(task: TaskItem, today: LocalDate): Boolean {
        if (task.completed || task.isInboxDump || task.dueDateIso.isBlank()) return false
        val parsed = runCatching { LocalDate.parse(task.dueDateIso.take(10)) }.getOrNull() ?: return false
        return parsed.isBefore(today)
    }

    fun isDueToday(task: TaskItem, today: LocalDate): Boolean {
        if (task.completed || task.isInboxDump || task.dueDateIso.isBlank()) return false
        val parsed = runCatching { LocalDate.parse(task.dueDateIso.take(10)) }.getOrNull() ?: return false
        return parsed.isEqual(today)
    }

    fun formatCompactNagLabel(counts: TaskCounts): String {
        val parts = mutableListOf<String>()
        if (counts.overdue > 0) parts += "${counts.overdue} late"
        if (counts.inbox > 0) parts += "${counts.inbox} inbox"
        if (counts.dueToday > 0 && parts.size < 2) parts += "${counts.dueToday} today"
        return parts.joinToString(" · ")
    }
}

object StepFormatter {
    fun formatCompact(steps: Int): String {
        val safe = steps.coerceAtLeast(0)
        return if (safe >= 1000) {
            String.format(Locale.US, "%.1fk", safe / 1000.0)
        } else {
            safe.toString()
        }
    }
}

object DailyAnchorLogic {
    fun shouldShow(
        settings: WidgetSettings,
        today: LocalDate,
        nowTime: LocalTime
    ): Boolean {
        if (!settings.dailyAnchorEnabled) return false
        if (settings.dailyAnchorLabel.isBlank()) return false
        if (settings.dailyAnchorCompletedDate == today.toString()) return false
        val hour = nowTime.hour
        return hour in settings.dailyAnchorStartHour..settings.dailyAnchorEndHour
    }
}

object SleepCardFormatter {
    private const val MAX_STAT_CHIP_AGE_MS = 24 * 3_600_000L

    fun isFreshForStatChip(sleep: SleepQualitySummary, nowEpochMs: Long): Boolean {
        if (sleep.wakeEpochMs <= 0L) return true
        val ageMs = nowEpochMs - sleep.wakeEpochMs
        return ageMs in 0L..MAX_STAT_CHIP_AGE_MS
    }

    fun formatCard(sleep: SleepQualitySummary): ContextCard {
        val duration = sleep.formattedDuration()
        val hasDip = sleep.hasLowSpO2Dip

        val detail = buildString {
            append(duration)
            when {
                hasDip && sleep.minSpO2Pct != null -> {
                    append(" · Low SpO2 ${sleep.minSpO2Pct}%")
                    if (sleep.awakeCount > 0) append(" · ${sleep.awakeCount}w")
                }
                sleep.avgSpO2Pct != null && sleep.minSpO2Pct != null -> {
                    append(" · SpO2 ${sleep.avgSpO2Pct}% (min ${sleep.minSpO2Pct}%)")
                }
                sleep.avgSpO2Pct != null -> {
                    append(" · SpO2 ${sleep.avgSpO2Pct}%")
                }
                sleep.awakeMinutes > 0 -> {
                    append(" · ${sleep.awakeMinutes}m awake")
                }
                else -> {
                    append(" · ${sleep.qualityLabel}")
                }
            }
        }

        return ContextCard(
            id = "sleep_recap",
            badgeEmoji = if (hasDip) "⚠️" else "😴",
            text = detail,
            isUrgent = hasDip,
            iconType = if (hasDip) ContextIconType.ALERT else ContextIconType.SLEEP
        )
    }

    fun formatCompactChip(sleep: SleepQualitySummary): String {
        val duration = sleep.formattedCompactDuration()
        return when {
            sleep.hasLowSpO2Dip && sleep.minSpO2Pct != null -> "$duration · ${sleep.minSpO2Pct}%"
            sleep.avgSpO2Pct != null -> "$duration · ${sleep.avgSpO2Pct}%"
            else -> duration
        }
    }
}

object WidgetPriorityEngine {
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")
    private val intFormatter: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)

    /**
     * Builds the ordered list of active contextual cards so the highest-priority item
     * appears first and the user can tap to cycle when multiple items are active.
     */
    fun buildCards(
        snapshot: WidgetSnapshot,
        settings: WidgetSettings,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<ContextCard> {
        val cards = mutableListOf<ContextCard>()
        val localNow = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalTime()

        // 1. Imminent or in-progress Outlook meeting (within 45 min)
        snapshot.nextEvent?.let { event ->
            val minsUntil = ((event.startEpochMs - nowEpochMs) / 60_000L).toInt()
            val isInProgress = nowEpochMs in event.startEpochMs..event.endEpochMs
            if (isInProgress) {
                cards += ContextCard(
                    id = "meeting_now_${event.id}",
                    badgeEmoji = "📅",
                    text = "${event.title} · Now",
                    actionLabel = if (event.joinUrl != null) "Join" else null,
                    actionUrl = event.joinUrl,
                    isUrgent = true
                )
            } else if (minsUntil in 0..45) {
                val label = if (minsUntil <= 1) "in 1m" else "in ${minsUntil}m"
                cards += ContextCard(
                    id = "meeting_soon_${event.id}",
                    badgeEmoji = "📅",
                    text = "${event.title} $label",
                    actionLabel = if (event.joinUrl != null) "Join" else null,
                    actionUrl = event.joinUrl,
                    isUrgent = minsUntil <= 15
                )
            }
        }

        // 2. Live Outlook notification alert (works even on MDM-restricted Outlook accounts)
        snapshot.activeOutlookNotification?.let { notif ->
            val ageMinutes = (nowEpochMs - notif.postedAtEpochMs) / 60_000L
            if (ageMinutes in 0..60 && cards.none { it.text.contains(notif.title, ignoreCase = true) }) {
                val combined = if (notif.subtitle.isNotBlank()) "${notif.title} · ${notif.subtitle}" else notif.title
                cards += ContextCard(
                    id = "outlook_notif_${notif.key}",
                    badgeEmoji = "🔔",
                    text = combined,
                    actionLabel = if (notif.joinUrl != null) "Join" else null,
                    actionUrl = notif.joinUrl,
                    isUrgent = true
                )
            }
        }

        val validDevices = snapshot.bluetoothDevices.filter { it.batteryPercent in 0..100 }
        val watchDevice = validDevices.firstOrNull { it.kind == BluetoothDeviceKind.WATCH }

        // 3. Urgent Pixel Watch alerts ("Put it back on", "Left Watch behind?", or Low Watch Battery)
        snapshot.watchAlert?.let { alert ->
            val suppressedBecauseConnected =
                alert.type == WatchAlertType.DISCONNECTED_LEFT_BEHIND && watchDevice != null
            val ageMins = (nowEpochMs - alert.postedAtEpochMs) / 60_000L
            val maxAge = when (alert.type) {
                WatchAlertType.CHARGED_PUT_BACK_ON -> 60L
                WatchAlertType.DISCONNECTED_LEFT_BEHIND -> 20L
            }
            if (!suppressedBecauseConnected && ageMins in 0..maxAge) {
                cards += ContextCard(
                    id = "watch_alert_${alert.type.name}",
                    badgeEmoji = "⌚",
                    text = alert.message,
                    isUrgent = true
                )
            }
        }

        if (watchDevice != null && watchDevice.batteryPercent <= settings.watchLowBatteryThreshold) {
            cards += ContextCard(
                id = "watch_low_battery",
                badgeEmoji = "🪫",
                text = "${watchDevice.deviceName} ${watchDevice.batteryPercent}% · Charge soon",
                isUrgent = true
            )
        }

        // 4. Imminent rain alert from Google Weather / Open-Meteo
        snapshot.weather?.let { w ->
            val rainMins = w.rainStartsInMinutes
            if (rainMins != null && rainMins in 0..90 && w.rainProbabilityPct >= 45) {
                val rainText = when {
                    rainMins <= 5 -> "Rain now · ${w.rainProbabilityPct}%"
                    else -> "Rain in ~${rainMins}m · Grab umbrella"
                }
                cards += ContextCard(
                    id = "weather_rain",
                    badgeEmoji = "☔",
                    text = rainText,
                    isUrgent = true
                )
            }
        }

        // 4.5. Active YouTube Music "Now Playing" card
        snapshot.activeMedia?.let { media ->
            val ageMs = if (media.updatedAtEpochMs > 0L) nowEpochMs - media.updatedAtEpochMs else 0L
            if (media.isPlaying && media.title.isNotBlank() && ageMs in 0..MEDIA_STALE_MS) {
                val text = if (media.artist.isNotBlank()) {
                    "${media.title} · ${media.artist}"
                } else {
                    media.title
                }
                cards += ContextCard(
                    id = "media_yt_music",
                    badgeEmoji = "🎵",
                    text = text,
                    iconType = ContextIconType.MUSIC
                )
            }
        }

        // 5. Overnight Sleep Quality / Sleep Apnea Morning Recap (from Pixel Watch via Health Connect)
        if (settings.showMorningSleepCard) {
            snapshot.sleepSummary?.let { sleep ->
                val hoursSinceWake = if (sleep.wakeEpochMs > 0L) {
                    (nowEpochMs - sleep.wakeEpochMs) / 3_600_000L
                } else {
                    0L
                }
                val windowHours = if (sleep.hasLowSpO2Dip) {
                    max(settings.sleepRecapHoursAfterWake, 10)
                } else {
                    settings.sleepRecapHoursAfterWake
                }
                if (hoursSinceWake in 0..windowHours.toLong()) {
                    cards += SleepCardFormatter.formatCard(sleep)
                }
            }
        }

        // 5.5. Connected AirPods via LibrePods (exact Left / Right / Case % & ANC mode)
        val airPods = snapshot.airPodsStatus?.takeIf { status ->
            val ageMs = if (status.updatedAtEpochMs > 0L) nowEpochMs - status.updatedAtEpochMs else 0L
            status.formatDetailLine().isNotBlank() && ageMs in 0..AIRPODS_STALE_MS
        }
        if (airPods != null) {
            val header = if (!airPods.noiseControlMode.isNullOrBlank()) {
                "${airPods.deviceName} (${airPods.noiseControlMode})"
            } else {
                airPods.deviceName
            }
            cards += ContextCard(
                id = "airpods_librepods",
                badgeEmoji = "🎧",
                text = "$header · ${airPods.formatDetailLine()}",
                isUrgent = airPods.isLowBattery,
                iconType = ContextIconType.EARBUDS
            )
        }

        // 6. Connected Watch + Earbuds battery summary
        if (validDevices.isNotEmpty()) {
            val audioDevice = validDevices.firstOrNull {
                it.kind == BluetoothDeviceKind.AUDIO &&
                    !(airPods != null && it.deviceName.contains("pod", ignoreCase = true))
            }
            val otherDevice = validDevices.firstOrNull { it.kind == BluetoothDeviceKind.OTHER }
            when {
                watchDevice != null && audioDevice != null -> {
                    cards += ContextCard(
                        id = "bluetooth_watch_and_audio",
                        badgeEmoji = "⌚",
                        text = "${watchDevice.batteryPercent}% · Buds ${audioDevice.batteryPercent}%"
                    )
                }
                watchDevice != null -> {
                    cards += ContextCard(
                        id = "bluetooth_watch",
                        badgeEmoji = "⌚",
                        text = "${watchDevice.deviceName} · ${watchDevice.batteryPercent}%"
                    )
                }
                audioDevice != null -> {
                    cards += ContextCard(
                        id = "bluetooth_audio",
                        badgeEmoji = "🎧",
                        text = "${audioDevice.deviceName} · ${audioDevice.batteryPercent}%"
                    )
                }
                otherDevice != null -> {
                    cards += ContextCard(
                        id = "bluetooth_other",
                        badgeEmoji = "🔋",
                        text = "${otherDevice.deviceName} · ${otherDevice.batteryPercent}%"
                    )
                }
            }
        }

        // 7. Daily Steps / Afternoon ADHD Movement Nudge (from Pixel Watch via Health Connect)
        if (settings.showStepsCard) {
            snapshot.stepProgress?.let { steps ->
                val effectiveGoal = settings.dailyStepGoal.coerceAtLeast(1)
                val formattedSteps = intFormatter.format(steps.stepsToday)
                val formattedGoal = intFormatter.format(effectiveGoal)
                val isLowAfternoon = localNow.hour >= 14 && steps.stepsToday < (effectiveGoal * 0.5)
                val stepText = if (isLowAfternoon) {
                    "$formattedSteps steps · Quick walk?"
                } else {
                    "$formattedSteps / $formattedGoal steps"
                }
                cards += ContextCard(
                    id = "health_steps",
                    badgeEmoji = "👟",
                    text = stepText
                )
            }
        }

        // 8. Later upcoming Outlook meeting today (> 45 min away)
        snapshot.nextEvent?.let { event ->
            val minsUntil = ((event.startEpochMs - nowEpochMs) / 60_000L).toInt()
            if (minsUntil > 45) {
                val startTimeStr = Instant.ofEpochMilli(event.startEpochMs)
                    .atZone(zoneId)
                    .format(timeFormatter)
                cards += ContextCard(
                    id = "meeting_later_${event.id}",
                    badgeEmoji = "📅",
                    text = "${event.title} at $startTimeStr"
                )
            }
        }

        // 9. Calm weather summary fallback
        snapshot.weather?.let { w ->
            val hiLo = w.displayHighLow(settings.useFahrenheit)
            val summary = if (hiLo != null) "${w.conditionText} · $hiLo" else w.conditionText
            cards += ContextCard(
                id = "weather_calm",
                badgeEmoji = w.iconEmoji,
                text = summary
            )
        }

        if (cards.isEmpty()) {
            cards += ContextCard(
                id = "empty_default",
                badgeEmoji = "✨",
                text = "All clear · Tap to configure"
            )
        }

        return cards
    }

    fun selectActiveCard(cards: List<ContextCard>, activeIndex: Int): Pair<ContextCard, Int> {
        if (cards.isEmpty()) {
            return ContextCard("fallback", "✨", "All clear", iconType = ContextIconType.SPARKLE) to 0
        }
        val normalized = ((activeIndex % cards.size) + cards.size) % cards.size
        return cards[normalized] to normalized
    }

    /**
     * Filters [buildCards] down to items genuinely "in context right now" for the
     * auto-rotating billboard carousel — dropping redundant static filler (like calm weather
     * already shown in the hero header, or static watch/steps already shown in the stat strip)
     * unless nothing else is active.
     */
    fun buildRightNowBillboardCards(
        snapshot: WidgetSnapshot,
        settings: WidgetSettings,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<ContextCard> {
        val allCards = buildCards(snapshot, settings, nowEpochMs, zoneId)
        val rightNow = allCards.filter { card ->
            when {
                card.id == "weather_calm" -> false
                card.id == "bluetooth_watch" -> false
                card.id == "bluetooth_watch_and_audio" -> false
                card.id == "health_steps" -> card.text.contains("Quick walk?", ignoreCase = true)
                card.id == "empty_default" -> false
                else -> true
            }
        }
        return if (rightNow.isNotEmpty()) rightNow else allCards.take(1)
    }

    fun resolveIconType(card: ContextCard): ContextIconType = when {
        card.iconType != ContextIconType.SPARKLE -> card.iconType
        card.id.startsWith("meeting_") -> ContextIconType.CALENDAR
        card.id.startsWith("outlook_notif_") -> ContextIconType.NOTIFICATION
        card.id.startsWith("watch_alert_") -> ContextIconType.WATCH
        card.id == "watch_low_battery" -> ContextIconType.BATTERY_LOW
        card.id == "weather_rain" -> ContextIconType.RAIN
        card.id == "sleep_recap" -> if (card.isUrgent) ContextIconType.ALERT else ContextIconType.SLEEP
        card.id == "media_yt_music" -> ContextIconType.MUSIC
        card.id == "airpods_librepods" || card.id == "bluetooth_audio" -> ContextIconType.EARBUDS
        card.id.startsWith("bluetooth_") -> ContextIconType.WATCH
        card.id == "health_steps" -> ContextIconType.STEPS
        card.id == "weather_calm" -> ContextIconType.WEATHER
        else -> ContextIconType.SPARKLE
    }

    private const val MEDIA_STALE_MS = 4 * 3_600_000L
    private const val AIRPODS_STALE_MS = 6 * 3_600_000L
}
