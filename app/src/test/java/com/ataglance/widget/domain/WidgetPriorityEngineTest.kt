package com.ataglance.widget.domain

import com.ataglance.widget.data.weather.OpenMeteoRainResolver
import com.ataglance.widget.model.BluetoothBatteryInfo
import com.ataglance.widget.model.CalendarEventItem
import com.ataglance.widget.model.TaskItem
import com.ataglance.widget.model.WeatherSnapshot
import com.ataglance.widget.model.WidgetSettings
import com.ataglance.widget.model.WidgetSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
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
            bluetoothDevice = BluetoothBatteryInfo(
                deviceName = "Pixel Buds Pro",
                batteryPercent = 82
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
        assertTrue(cards[2].text.contains("Pixel Buds Pro · 82%"))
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
}
