package com.ataglance.widget.domain

import com.ataglance.widget.data.bluetooth.LibrePodsNotificationParser
import com.ataglance.widget.data.weather.OpenMeteoRainResolver
import com.ataglance.widget.model.AirPodsBatteryStatus
import com.ataglance.widget.model.BluetoothBatteryInfo
import com.ataglance.widget.model.BluetoothDeviceKind
import com.ataglance.widget.model.CalendarEventItem
import com.ataglance.widget.model.ContextIconType
import com.ataglance.widget.model.MediaPlaybackSnapshot
import com.ataglance.widget.model.SleepQualitySummary
import com.ataglance.widget.model.StepProgressSnapshot
import com.ataglance.widget.model.TaskItem
import com.ataglance.widget.model.WatchAlertType
import com.ataglance.widget.model.WatchStatusAlert
import com.ataglance.widget.model.WeatherSnapshot
import com.ataglance.widget.model.WidgetSettings
import com.ataglance.widget.model.WidgetSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class WidgetPriorityEngineTest {

    @Test
    fun meetingLinkExtractorFindsTeamsZoomMeetAndWebex() {
        assertEquals(
            "https://teams.microsoft.com/l/meetup-join/abc123",
            MeetingLinkExtractor.extract("Join here: https://teams.microsoft.com/l/meetup-join/abc123.")
        )
        assertEquals(
            "https://us02web.zoom.us/j/123456789",
            MeetingLinkExtractor.extract("Location", "https://us02web.zoom.us/j/123456789")
        )
        assertEquals(
            "https://meet.google.com/abc-defg-hij",
            MeetingLinkExtractor.extract("Video: https://meet.google.com/abc-defg-hij")
        )
        assertNull(MeetingLinkExtractor.extract("Conference Room B", "No link here"))
    }

    @Test
    fun taskSummaryCalculatorCountsOverdueTodayAndUpcoming() {
        val today = LocalDate.of(2026, 12, 25)
        val tasks = listOf(
            TaskItem("1", "Late 1", "2026-12-23", completed = false),
            TaskItem("2", "Late 2", "2026-12-24", completed = false),
            TaskItem("3", "Done late", "2026-12-20", completed = true),
            TaskItem("4", "Today 1", "2026-12-25", completed = false),
            TaskItem("5", "Tomorrow", "2026-12-26", completed = false),
            TaskItem("6", "Undated", "", completed = false)
        )

        val counts = TaskSummaryCalculator.compute(tasks, today)
        assertEquals(2, counts.overdue)
        assertEquals(1, counts.dueToday)
        assertEquals(2, counts.upcoming)
        assertTrue(counts.hasAlert)
    }

    @Test
    fun dailyAnchorRespectsTimeWindowAndCompletionDate() {
        val today = LocalDate.of(2026, 12, 25)
        val settings = WidgetSettings(
            dailyAnchorEnabled = true,
            dailyAnchorLabel = "Meds",
            dailyAnchorStartHour = 7,
            dailyAnchorEndHour = 21,
            dailyAnchorCompletedDate = ""
        )

        assertTrue(DailyAnchorLogic.shouldShow(settings, today, LocalTime.of(8, 30)))
        assertFalse(DailyAnchorLogic.shouldShow(settings, today, LocalTime.of(6, 0)))
        assertFalse(
            DailyAnchorLogic.shouldShow(
                settings.copy(dailyAnchorCompletedDate = "2026-12-25"),
                today,
                LocalTime.of(10, 0)
            )
        )
        assertTrue(
            DailyAnchorLogic.shouldShow(
                settings.copy(dailyAnchorCompletedDate = "2026-12-24"),
                today,
                LocalTime.of(10, 0)
            )
        )
    }

    @Test
    fun priorityEngineOrdersImminentMeetingAheadOfRainAndBluetooth() {
        val now = 1_700_000_000_000L
        val snapshot = WidgetSnapshot(
            weather = WeatherSnapshot(
                temperatureF = 64,
                highF = 70,
                lowF = 55,
                conditionText = "Cloudy",
                iconEmoji = "☁️",
                rainStartsInMinutes = 20,
                rainProbabilityPct = 70
            ),
            nextEvent = CalendarEventItem(
                id = "evt_1",
                title = "Design Sync",
                startEpochMs = now + 12 * 60_000L,
                endEpochMs = now + 42 * 60_000L,
                joinUrl = "https://teams.microsoft.com/l/meetup-join/xyz"
            ),
            bluetoothDevices = listOf(
                BluetoothBatteryInfo(
                    deviceName = "Pixel Watch",
                    batteryPercent = 74,
                    kind = BluetoothDeviceKind.WATCH
                ),
                BluetoothBatteryInfo(
                    deviceName = "Pixel Buds Pro",
                    batteryPercent = 82,
                    kind = BluetoothDeviceKind.AUDIO
                )
            )
        )

        val cards = WidgetPriorityEngine.buildCards(
            snapshot = snapshot,
            settings = WidgetSettings(),
            nowEpochMs = now,
            zoneId = ZoneOffset.UTC
        )

        assertEquals(4, cards.size)
        assertTrue(cards[0].text.contains("Design Sync in 12m"))
        assertEquals("Join", cards[0].actionLabel)
        assertTrue(cards[1].text.contains("Rain in ~20m"))
        assertEquals("⌚", cards[2].badgeEmoji)
        assertEquals("74% · Buds 82%", cards[2].text)
        assertTrue(cards[3].text.contains("Cloudy"))

        val (cycled, idx) = WidgetPriorityEngine.selectActiveCard(cards, 5)
        assertEquals(1, idx)
        assertEquals(cards[1].id, cycled.id)
    }

    @Test
    fun openMeteoRainResolverChecksUpcomingHoursAcrossMidnight() {
        val hourlyTimes = listOf(
            "2026-12-25T00:00",
            "2026-12-25T01:00",
            "2026-12-25T23:00",
            "2026-12-26T00:00",
            "2026-12-26T01:00"
        )
        // High rain probability at 00:00 on 12-25 (past) should be ignored when current time is 23:15;
        // 01:00 on 12-26 (105 minutes ahead) should be picked instead.
        val hourlyProbs = listOf(90, 85, 10, 20, 65)

        val (mins, prob) = OpenMeteoRainResolver.resolveUpcomingRain(
            currentTimeIso = "2026-12-25T23:15",
            hourlyTimes = hourlyTimes,
            hourlyPrecipProbs = hourlyProbs,
            currentPrecipPct = 10,
            wmoCode = 2
        )

        assertEquals(105, mins)
        assertEquals(65, prob)
    }

    @Test
    fun openMeteoRainResolverPromotesActiveRainWmoCodeEvenWhenPrecipPctLow() {
        val (mins, prob) = OpenMeteoRainResolver.resolveUpcomingRain(
            currentTimeIso = "2026-12-25T14:00",
            hourlyTimes = emptyList(),
            hourlyPrecipProbs = emptyList(),
            currentPrecipPct = 15,
            wmoCode = 61 // Rain
        )

        assertEquals(0, mins)
        assertTrue(prob >= 80)
    }

    @Test
    fun sleepApneaLowSpO2DipIsFlaggedUrgentAndVisibleLonger() {
        val wakeMs = Instant.parse("2026-12-25T07:00:00Z").toEpochMilli()
        val sevenHoursLater = Instant.parse("2026-12-25T14:00:00Z").toEpochMilli()

        val dipSleep = SleepQualitySummary(
            totalSleepMinutes = 400, // 6h 40m
            awakeMinutes = 35,
            awakeCount = 4,
            avgSpO2Pct = 92,
            minSpO2Pct = 88,
            wakeEpochMs = wakeMs
        )
        assertTrue(dipSleep.hasLowSpO2Dip)
        assertEquals("Low SpO2 dip", dipSleep.qualityLabel)

        val cards = WidgetPriorityEngine.buildCards(
            snapshot = WidgetSnapshot(sleepSummary = dipSleep),
            settings = WidgetSettings(sleepRecapHoursAfterWake = 4),
            nowEpochMs = sevenHoursLater,
            zoneId = ZoneOffset.UTC
        )

        val sleepCard = cards.first { it.id == "sleep_recap" }
        assertEquals("⚠️", sleepCard.badgeEmoji)
        assertTrue(sleepCard.isUrgent)
        assertTrue(sleepCard.text.contains("Low SpO2 88%"))
    }

    @Test
    fun watchChargedLowBatteryAndAfternoonStepNudgeSurfaceCorrectly() {
        val afternoonMs = Instant.parse("2026-12-25T15:30:00Z").toEpochMilli()
        val snapshot = WidgetSnapshot(
            watchAlert = WatchStatusAlert(
                type = WatchAlertType.CHARGED_PUT_BACK_ON,
                deviceName = "Pixel Watch",
                message = "Watch 100% · Put it back on",
                postedAtEpochMs = afternoonMs - 10 * 60_000L
            ),
            bluetoothDevices = listOf(
                BluetoothBatteryInfo("Pixel Watch", 18, BluetoothDeviceKind.WATCH)
            ),
            stepProgress = StepProgressSnapshot(
                stepsToday = 2400,
                goalSteps = 8000,
                updatedAtEpochMs = afternoonMs
            )
        )

        val cards = WidgetPriorityEngine.buildCards(
            snapshot = snapshot,
            settings = WidgetSettings(watchLowBatteryThreshold = 25),
            nowEpochMs = afternoonMs,
            zoneId = ZoneOffset.UTC
        )

        assertTrue(cards.any { it.id == "watch_alert_CHARGED_PUT_BACK_ON" && it.text.contains("Put it back on") })
        assertTrue(cards.any { it.id == "watch_low_battery" && it.text.contains("18% · Charge soon") })
        val stepCard = cards.first { it.id == "health_steps" }
        assertTrue(stepCard.text.contains("Quick walk?"))
    }

    @Test
    fun sleepCardFormatIsCompactForWidgetWidth() {
        val summary = SleepQualitySummary(
            totalSleepMinutes = 438, // 7h 18m
            avgSpO2Pct = 95,
            minSpO2Pct = 91
        )
        val card = SleepCardFormatter.formatCard(summary)
        assertEquals("😴", card.badgeEmoji)
        assertEquals("7h 18m · SpO2 95% (min 91%)", card.text)

        val wakeMs = Instant.parse("2026-12-25T07:00:00Z").toEpochMilli()
        val withWake = summary.copy(wakeEpochMs = wakeMs)
        assertTrue(SleepCardFormatter.isFreshForStatChip(withWake, wakeMs + 12 * 3_600_000L))
        assertFalse(SleepCardFormatter.isFreshForStatChip(withWake, wakeMs + 26 * 3_600_000L))
    }

    @Test
    fun invalidWatchBatteryDoesNotTriggerLowBatteryAndStepGoalUsesLiveSettings() {
        val morningMs = Instant.parse("2026-12-25T10:00:00Z").toEpochMilli()
        val afternoonMs = Instant.parse("2026-12-25T15:00:00Z").toEpochMilli()
        val snapshot = WidgetSnapshot(
            bluetoothDevices = listOf(
                BluetoothBatteryInfo("Pixel Watch", -1, BluetoothDeviceKind.WATCH)
            ),
            stepProgress = StepProgressSnapshot(
                stepsToday = 4620,
                goalSteps = 8000,
                updatedAtEpochMs = morningMs
            )
        )

        val morningCards = WidgetPriorityEngine.buildCards(
            snapshot = snapshot,
            settings = WidgetSettings(dailyStepGoal = 10000, watchLowBatteryThreshold = 25),
            nowEpochMs = morningMs,
            zoneId = ZoneOffset.UTC
        )
        assertFalse(morningCards.any { it.id == "watch_low_battery" })
        assertEquals("4,620 / 10,000 steps", morningCards.first { it.id == "health_steps" }.text)

        val afternoonCards = WidgetPriorityEngine.buildCards(
            snapshot = snapshot,
            settings = WidgetSettings(dailyStepGoal = 10000),
            nowEpochMs = afternoonMs,
            zoneId = ZoneOffset.UTC
        )
        assertTrue(afternoonCards.first { it.id == "health_steps" }.text.contains("Quick walk?"))
    }

    @Test
    fun inboxDumpsCountSeparatelyAndFormatCompactNagLabels() {
        val today = LocalDate.of(2026, 12, 26)
        val inboxOnly = listOf(
            TaskItem("inbox_1", "Idea 1", dueDateIso = "", isInboxDump = true),
            TaskItem("inbox_2", "Idea 2", dueDateIso = "2026-12-20", isInboxDump = true),
            TaskItem("inbox_done", "Done", dueDateIso = "", completed = true, isInboxDump = true)
        )
        val inboxCounts = TaskSummaryCalculator.compute(inboxOnly, today)
        assertEquals(0, inboxCounts.overdue)
        assertEquals(0, inboxCounts.dueToday)
        assertEquals(2, inboxCounts.inbox)
        assertTrue(inboxCounts.hasAlert)
        assertFalse(TaskSummaryCalculator.isOverdue(inboxOnly[1], today))
        assertEquals("2 inbox", TaskSummaryCalculator.formatCompactNagLabel(inboxCounts))

        val mixed = inboxOnly + listOf(
            TaskItem("late_1", "Late", dueDateIso = "2026-12-24"),
            TaskItem("today_1", "Today", dueDateIso = "2026-12-26")
        )
        val mixedCounts = TaskSummaryCalculator.compute(mixed, today)
        assertEquals("1 late · 2 inbox", TaskSummaryCalculator.formatCompactNagLabel(mixedCounts))
    }

    @Test
    fun compactFormattersAndIconResolverProduceClean4x2Values() {
        assertEquals("4.6k", StepFormatter.formatCompact(4620))
        assertEquals("850", StepFormatter.formatCompact(850))
        assertEquals("0", StepFormatter.formatCompact(-15))

        val normalSleep = SleepQualitySummary(totalSleepMinutes = 438, avgSpO2Pct = 95, minSpO2Pct = 91)
        assertEquals("7h18m · 95%", SleepCardFormatter.formatCompactChip(normalSleep))

        val dipSleep = SleepQualitySummary(totalSleepMinutes = 360, avgSpO2Pct = 92, minSpO2Pct = 88)
        assertEquals("6h · 88%", SleepCardFormatter.formatCompactChip(dipSleep))

        val weather = WeatherSnapshot(temperatureF = 68, highF = 72, lowF = 55, conditionText = "Clear", iconEmoji = "☀️")
        assertEquals("72°/55°", weather.displayCompactHighLow(useFahrenheit = true))
        assertEquals("22°/12°", weather.displayCompactHighLow(useFahrenheit = false))

        assertEquals(
            com.ataglance.widget.model.ContextIconType.ALERT,
            WidgetPriorityEngine.resolveIconType(SleepCardFormatter.formatCard(dipSleep))
        )
        assertEquals(
            ContextIconType.CALENDAR,
            WidgetPriorityEngine.resolveIconType(
                com.ataglance.widget.model.ContextCard(id = "meeting_soon_1", badgeEmoji = "📅", text = "Sync")
            )
        )
    }

    @Test
    fun librePodsParserExtractsLeftRightCaseAndNoiseControl() {
        val labeled = LibrePodsNotificationParser.parse(
            title = "Zach's AirPods Pro",
            text = "Left: 92% · Right: 88% · Case: 74% · Noise Cancellation",
            nowEpochMs = 1_700_000_000_000L
        )
        assertEquals("Zach's AirPods Pro", labeled?.deviceName)
        assertEquals(92, labeled?.leftPercent)
        assertEquals(88, labeled?.rightPercent)
        assertEquals(74, labeled?.casePercent)
        assertEquals(88, labeled?.displayPercent)
        assertEquals("ANC", labeled?.noiseControlMode)
        assertEquals("L 92% · R 88% · Case 74%", labeled?.formatDetailLine())

        val positional = LibrePodsNotificationParser.parse(
            title = "LibrePods",
            text = "95%  90%  60%",
            nowEpochMs = 1_700_000_000_000L
        )
        assertEquals("AirPods", positional?.deviceName)
        assertEquals(95, positional?.leftPercent)
        assertEquals(90, positional?.rightPercent)
        assertEquals(60, positional?.casePercent)

        val disconnected = LibrePodsNotificationParser.parse(
            title = "LibrePods",
            text = "AirPods disconnected"
        )
        assertNull(disconnected)
    }

    @Test
    fun priorityEngineIncludesYouTubeMusicAndLibrePodsAirPodsCards() {
        val now = Instant.parse("2026-12-25T10:00:00Z").toEpochMilli()
        val snapshot = WidgetSnapshot(
            activeMedia = MediaPlaybackSnapshot(
                packageName = "com.google.android.apps.youtube.music",
                title = "Midnight City",
                artist = "M83",
                isPlaying = true,
                updatedAtEpochMs = now - 60_000L
            ),
            airPodsStatus = AirPodsBatteryStatus(
                deviceName = "AirPods Pro",
                leftPercent = 92,
                rightPercent = 88,
                casePercent = 74,
                noiseControlMode = "ANC",
                updatedAtEpochMs = now - 30_000L
            ),
            bluetoothDevices = listOf(
                BluetoothBatteryInfo("Pixel Watch", 74, BluetoothDeviceKind.WATCH),
                BluetoothBatteryInfo("Zach's AirPods Pro", 90, BluetoothDeviceKind.AUDIO)
            )
        )

        val cards = WidgetPriorityEngine.buildCards(
            snapshot = snapshot,
            settings = WidgetSettings(),
            nowEpochMs = now,
            zoneId = ZoneOffset.UTC
        )

        assertEquals("media_yt_music", cards[0].id)
        assertEquals("Midnight City · M83", cards[0].text)
        assertEquals(ContextIconType.MUSIC, WidgetPriorityEngine.resolveIconType(cards[0]))

        val airPodsCard = cards.first { it.id == "airpods_librepods" }
        assertEquals("AirPods Pro (ANC) · L 92% · R 88% · Case 74%", airPodsCard.text)
        assertEquals(ContextIconType.EARBUDS, WidgetPriorityEngine.resolveIconType(airPodsCard))
        assertFalse(cards.any { it.id == "bluetooth_watch_and_audio" })
        assertTrue(cards.any { it.id == "bluetooth_watch" })

        val billboard = WidgetPriorityEngine.buildRightNowBillboardCards(
            snapshot = snapshot.copy(
                weather = WeatherSnapshot(68, 72, 55, "Partly Cloudy", "⛅"),
                stepProgress = StepProgressSnapshot(4620, 8000, now)
            ),
            settings = WidgetSettings(),
            nowEpochMs = now,
            zoneId = ZoneOffset.UTC
        )
        assertTrue(billboard.any { it.id == "media_yt_music" })
        assertTrue(billboard.any { it.id == "airpods_librepods" })
        assertFalse(billboard.any { it.id == "weather_calm" })
        assertFalse(billboard.any { it.id == "bluetooth_watch" })
        assertFalse(billboard.any { it.id == "health_steps" })
    }

    @Test
    fun leftWatchBehindAlertIsSuppressedWhenWatchIsConnected() {
        val now = Instant.parse("2026-12-26T13:00:00Z").toEpochMilli()
        val disconnectAlert = WatchStatusAlert(
            type = WatchAlertType.DISCONNECTED_LEFT_BEHIND,
            deviceName = "Pixel Watch 5",
            message = "Left Pixel Watch 5 behind?",
            postedAtEpochMs = now - 60_000L
        )

        val connectedCards = WidgetPriorityEngine.buildCards(
            snapshot = WidgetSnapshot(
                watchAlert = disconnectAlert,
                bluetoothDevices = listOf(
                    BluetoothBatteryInfo("Pixel Watch 5", 82, BluetoothDeviceKind.WATCH)
                )
            ),
            settings = WidgetSettings(),
            nowEpochMs = now,
            zoneId = ZoneOffset.UTC
        )
        assertFalse(connectedCards.any { it.id == "watch_alert_DISCONNECTED_LEFT_BEHIND" })

        val disconnectedCards = WidgetPriorityEngine.buildCards(
            snapshot = WidgetSnapshot(watchAlert = disconnectAlert),
            settings = WidgetSettings(),
            nowEpochMs = now,
            zoneId = ZoneOffset.UTC
        )
        assertTrue(disconnectedCards.any { it.id == "watch_alert_DISCONNECTED_LEFT_BEHIND" })
    }
}
