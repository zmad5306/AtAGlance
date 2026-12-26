package com.ataglance.widget.domain

import com.ataglance.widget.model.CalendarEventItem
import com.ataglance.widget.model.ContextCard
import com.ataglance.widget.model.TaskCounts
import com.ataglance.widget.model.TaskItem
import com.ataglance.widget.model.WidgetSettings
import com.ataglance.widget.model.WidgetSnapshot
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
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

        for (task in tasks) {
            if (task.completed) continue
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
        return TaskCounts(overdue = overdue, dueToday = dueToday, upcoming = upcoming)
    }

    fun isOverdue(task: TaskItem, today: LocalDate): Boolean {
        if (task.completed || task.dueDateIso.isBlank()) return false
        val parsed = runCatching { LocalDate.parse(task.dueDateIso.take(10)) }.getOrNull() ?: return false
        return parsed.isBefore(today)
    }

    fun isDueToday(task: TaskItem, today: LocalDate): Boolean {
        if (task.completed || task.dueDateIso.isBlank()) return false
        val parsed = runCatching { LocalDate.parse(task.dueDateIso.take(10)) }.getOrNull() ?: return false
        return parsed.isEqual(today)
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

object WidgetPriorityEngine {
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")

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

        // 3. Imminent rain alert from Google Weather / Open-Meteo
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

        // 4. Connected Bluetooth device battery
        snapshot.bluetoothDevice?.let { bt ->
            if (bt.batteryPercent in 0..100) {
                cards += ContextCard(
                    id = "bluetooth_${bt.deviceName}",
                    badgeEmoji = "🎧",
                    text = "${bt.deviceName} · ${bt.batteryPercent}%"
                )
            }
        }

        // 5. Later upcoming Outlook meeting today (> 45 min away)
        snapshot.nextEvent?.let { event ->
            val minsUntil = ((event.startEpochMs - nowEpochMs) / 60_000L).toInt()
            if (minsUntil > 45) {
                val startTimeStr = Instant.ofEpochMilli(event.startEpochMs)
                    .atZone(zoneId)
                    .format(timeFormatter)
                cards += ContextCard(
                    id = "meeting_later_${event.id}",
                    badgeEmoji = "📅",
                    text = "${event.title} at $startTimeStr",
                    actionLabel = null,
                    actionUrl = null
                )
            }
        }

        // 6. Calm weather summary fallback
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
            return ContextCard("fallback", "✨", "All clear") to 0
        }
        val normalized = max(0, activeIndex) % cards.size
        return cards[normalized] to normalized
    }
}
