package com.ataglance.widget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import com.ataglance.widget.R
import com.ataglance.widget.data.WidgetStateStore
import com.ataglance.widget.domain.DailyAnchorLogic
import com.ataglance.widget.domain.SleepCardFormatter
import com.ataglance.widget.domain.StepFormatter
import com.ataglance.widget.domain.TaskSummaryCalculator
import com.ataglance.widget.domain.WidgetPriorityEngine
import com.ataglance.widget.model.BluetoothDeviceKind
import com.ataglance.widget.model.ContextIconType
import com.ataglance.widget.model.NagStyle
import com.ataglance.widget.model.PlacementMode
import com.ataglance.widget.model.WeatherSnapshot
import com.ataglance.widget.model.WidgetSettings
import com.ataglance.widget.model.WidgetSnapshot
import com.ataglance.widget.ui.MainActivity
import com.ataglance.widget.ui.QuickBrainDumpActivity
import com.ataglance.widget.ui.QuickTaskClearActivity
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

object AtAGlanceWidgetRenderer {

    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")

    suspend fun updateAllWidgets(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val component = ComponentName(context, AtAGlanceWidgetProvider::class.java)
        val ids = manager.getAppWidgetIds(component)
        if (ids.isEmpty()) return

        val store = WidgetStateStore(context)
        store.ensureSeededDemoTasksIfEmpty()
        val settings = store.getSettings()
        val snapshot = store.getSnapshot()

        val views = buildRemoteViews(context, settings, snapshot)
        for (appWidgetId in ids) {
            manager.updateAppWidget(appWidgetId, views)
        }
    }

    fun buildRemoteViews(
        context: Context,
        settings: WidgetSettings,
        snapshot: WidgetSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        today: LocalDate = LocalDate.now(),
        nowTime: LocalTime = LocalTime.now()
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_at_a_glance)

        // 1. Primary Line (adapts to Stock Pixel Launcher "Below Pixel Date" vs Full Top Row)
        val weather = snapshot.weather
        if (weather != null) {
            views.setViewVisibility(R.id.widget_primary_icon, View.VISIBLE)
            views.setImageViewResource(R.id.widget_primary_icon, resolveWeatherDrawable(weather))
        } else {
            views.setViewVisibility(R.id.widget_primary_icon, View.GONE)
        }

        val compactHiLo = weather?.displayCompactHighLow(settings.useFahrenheit)
        val primaryLine = when (settings.placementMode) {
            PlacementMode.TOP_ROW -> {
                val datePart = today.format(dateFormatter)
                if (weather != null) {
                    "$datePart · ${weather.displayTemp(settings.useFahrenheit)}"
                } else {
                    datePart
                }
            }
            PlacementMode.BELOW_PIXEL_DATE -> {
                if (weather != null) {
                    buildString {
                        append(weather.displayTemp(settings.useFahrenheit))
                        append(" · ")
                        append(weather.conditionText)
                        if (compactHiLo != null) {
                            append(" · ")
                            append(compactHiLo)
                        }
                    }
                } else {
                    "AtAGlance Ready"
                }
            }
        }
        views.setTextViewText(R.id.widget_primary_line, primaryLine)

        // Tapping header or stat chips opens the companion settings app
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_header_tap, openAppPendingIntent)

        // 2. Contextual Priority Slot + Prev/Next Pager
        val cards = WidgetPriorityEngine.buildCards(snapshot, settings, nowEpochMs)
        val (activeCard, activeIdx) = WidgetPriorityEngine.selectActiveCard(cards, snapshot.activeCardIndex)

        val contextIconRes = resolveContextDrawable(
            iconType = WidgetPriorityEngine.resolveIconType(activeCard),
            weather = weather
        )
        views.setImageViewResource(R.id.widget_context_icon, contextIconRes)
        views.setTextViewText(R.id.widget_context_text, activeCard.text)

        val nextIntent = Intent(context, AtAGlanceWidgetProvider::class.java).apply {
            action = AtAGlanceWidgetProvider.ACTION_NEXT_CARD
        }
        val nextPendingIntent = PendingIntent.getBroadcast(
            context,
            REQ_NEXT_CARD,
            nextIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_context_text, nextPendingIntent)
        views.setOnClickPendingIntent(R.id.widget_context_icon, nextPendingIntent)

        if (cards.size > 1) {
            views.setViewVisibility(R.id.widget_pager_container, View.VISIBLE)
            views.setTextViewText(R.id.widget_card_counter, "${activeIdx + 1}/${cards.size}")

            val prevIntent = Intent(context, AtAGlanceWidgetProvider::class.java).apply {
                action = AtAGlanceWidgetProvider.ACTION_PREV_CARD
            }
            val prevPendingIntent = PendingIntent.getBroadcast(
                context,
                REQ_PREV_CARD,
                prevIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_prev_card_btn, prevPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_next_card_btn, nextPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_card_counter, nextPendingIntent)
        } else {
            views.setViewVisibility(R.id.widget_pager_container, View.GONE)
        }

        // Optional 1-tap Join Meeting chip
        if (!activeCard.actionLabel.isNullOrBlank() && !activeCard.actionUrl.isNullOrBlank()) {
            views.setViewVisibility(R.id.widget_join_chip, View.VISIBLE)
            views.setTextViewText(R.id.widget_join_chip, "${activeCard.actionLabel} ↗")
            val joinIntent = Intent(Intent.ACTION_VIEW, Uri.parse(activeCard.actionUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            views.setOnClickPendingIntent(
                R.id.widget_join_chip,
                PendingIntent.getActivity(
                    context,
                    REQ_JOIN_MEETING,
                    joinIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        } else {
            views.setViewVisibility(R.id.widget_join_chip, View.GONE)
        }

        // 3. Glanceable 4x2 Health & Device Stat Strip (Watch Battery, Sleep/SpO2, Steps)
        val validWatch = snapshot.bluetoothDevices
            .firstOrNull { it.kind == BluetoothDeviceKind.WATCH && it.batteryPercent in 0..100 }
        val sleep = if (settings.showMorningSleepCard) {
            snapshot.sleepSummary?.takeIf { SleepCardFormatter.isFreshForStatChip(it, nowEpochMs) }
        } else {
            null
        }
        val steps = if (settings.showStepsCard) snapshot.stepProgress else null

        var visibleStats = 0

        if (validWatch != null) {
            visibleStats++
            val isLow = validWatch.batteryPercent <= settings.watchLowBatteryThreshold
            views.setViewVisibility(R.id.widget_chip_watch, View.VISIBLE)
            views.setInt(
                R.id.widget_chip_watch,
                "setBackgroundResource",
                if (isLow) R.drawable.bg_stat_chip_warn else R.drawable.bg_stat_chip
            )
            views.setImageViewResource(
                R.id.widget_chip_watch_icon,
                if (isLow) R.drawable.ic_battery_low else R.drawable.ic_watch
            )
            views.setTextViewText(R.id.widget_chip_watch_text, "${validWatch.batteryPercent}%")
            views.setOnClickPendingIntent(R.id.widget_chip_watch, openAppPendingIntent)
        } else {
            views.setViewVisibility(R.id.widget_chip_watch, View.GONE)
        }

        if (sleep != null) {
            visibleStats++
            views.setViewVisibility(R.id.widget_chip_sleep, View.VISIBLE)
            views.setInt(
                R.id.widget_chip_sleep,
                "setBackgroundResource",
                if (sleep.hasLowSpO2Dip) R.drawable.bg_stat_chip_warn else R.drawable.bg_stat_chip
            )
            views.setImageViewResource(
                R.id.widget_chip_sleep_icon,
                if (sleep.hasLowSpO2Dip) R.drawable.ic_alert_badge else R.drawable.ic_sleep_moon
            )
            views.setTextViewText(
                R.id.widget_chip_sleep_text,
                SleepCardFormatter.formatCompactChip(sleep)
            )
            views.setOnClickPendingIntent(R.id.widget_chip_sleep, openAppPendingIntent)
        } else {
            views.setViewVisibility(R.id.widget_chip_sleep, View.GONE)
        }

        if (steps != null) {
            visibleStats++
            views.setViewVisibility(R.id.widget_chip_steps, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_chip_steps_text,
                StepFormatter.formatCompact(steps.stepsToday)
            )
            views.setOnClickPendingIntent(R.id.widget_chip_steps, openAppPendingIntent)
        } else {
            views.setViewVisibility(R.id.widget_chip_steps, View.GONE)
        }

        views.setViewVisibility(
            R.id.widget_stats_row,
            if (visibleStats > 0) View.VISIBLE else View.GONE
        )

        // 4. ADHD Tasks & Inbox Nag Pill + Daily Anchor Pill
        val counts = TaskSummaryCalculator.compute(snapshot.tasks, today)
        val showAnchor = DailyAnchorLogic.shouldShow(settings, today, nowTime)

        if (!counts.hasAlert && !showAnchor) {
            views.setViewVisibility(R.id.widget_pills_row, View.GONE)
        } else {
            views.setViewVisibility(R.id.widget_pills_row, View.VISIBLE)
        }

        if (counts.hasAlert) {
            views.setViewVisibility(R.id.widget_tasks_nag_container, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_tasks_nag_text,
                TaskSummaryCalculator.formatCompactNagLabel(counts)
            )
            views.setViewVisibility(
                R.id.widget_tasks_nag_icon,
                if (counts.inbox > 0 && counts.overdue == 0) View.VISIBLE else View.GONE
            )

            if (counts.overdue > 0) {
                when (settings.nagStyle) {
                    NagStyle.LAVA_BLOBS -> {
                        views.setViewVisibility(R.id.widget_lava_flipper, View.VISIBLE)
                        views.setViewVisibility(R.id.widget_breathe_flipper, View.GONE)
                        views.setViewVisibility(R.id.widget_static_nag_bg, View.GONE)
                    }
                    NagStyle.BREATHING_GLOW -> {
                        views.setViewVisibility(R.id.widget_lava_flipper, View.GONE)
                        views.setViewVisibility(R.id.widget_breathe_flipper, View.VISIBLE)
                        views.setViewVisibility(R.id.widget_static_nag_bg, View.GONE)
                    }
                    NagStyle.HIGH_CONTRAST -> {
                        views.setViewVisibility(R.id.widget_lava_flipper, View.GONE)
                        views.setViewVisibility(R.id.widget_breathe_flipper, View.GONE)
                        views.setViewVisibility(R.id.widget_static_nag_bg, View.VISIBLE)
                        views.setImageViewResource(R.id.widget_static_nag_bg, R.drawable.bg_tasks_high_contrast)
                    }
                }
            } else {
                // Due-today or inbox-only: warm calm amber pill
                views.setViewVisibility(R.id.widget_lava_flipper, View.GONE)
                views.setViewVisibility(R.id.widget_breathe_flipper, View.GONE)
                views.setViewVisibility(R.id.widget_static_nag_bg, View.VISIBLE)
                views.setImageViewResource(R.id.widget_static_nag_bg, R.drawable.bg_tasks_today_pill)
            }

            val clearIntent = Intent(context, QuickTaskClearActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            views.setOnClickPendingIntent(
                R.id.widget_tasks_nag_container,
                PendingIntent.getActivity(
                    context,
                    REQ_QUICK_CLEAR,
                    clearIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        } else {
            views.setViewVisibility(R.id.widget_tasks_nag_container, View.GONE)
        }

        // 5. Daily Anchor Pill (e.g. "Meds")
        if (showAnchor) {
            views.setViewVisibility(R.id.widget_anchor_pill, View.VISIBLE)
            views.setTextViewText(R.id.widget_anchor_text, settings.dailyAnchorLabel)
            val anchorIntent = Intent(context, AtAGlanceWidgetProvider::class.java).apply {
                action = AtAGlanceWidgetProvider.ACTION_CHECK_ANCHOR
            }
            views.setOnClickPendingIntent(
                R.id.widget_anchor_pill,
                PendingIntent.getBroadcast(
                    context,
                    REQ_CHECK_ANCHOR,
                    anchorIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        } else {
            views.setViewVisibility(R.id.widget_anchor_pill, View.GONE)
        }

        // 6. Right-side Circular Quick Actions (+ Brain Dump and Gemini Live)
        views.setViewVisibility(
            R.id.widget_quick_add_btn,
            if (settings.showQuickAddButton) View.VISIBLE else View.GONE
        )
        views.setViewVisibility(
            R.id.widget_gemini_btn,
            if (settings.showGeminiLiveButton) View.VISIBLE else View.GONE
        )

        val quickAddIntent = Intent(context, QuickBrainDumpActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        views.setOnClickPendingIntent(
            R.id.widget_quick_add_btn,
            PendingIntent.getActivity(
                context,
                REQ_QUICK_ADD,
                quickAddIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        val geminiIntent = Intent(context, AtAGlanceWidgetProvider::class.java).apply {
            action = AtAGlanceWidgetProvider.ACTION_LAUNCH_GEMINI_LIVE
        }
        views.setOnClickPendingIntent(
            R.id.widget_gemini_btn,
            PendingIntent.getBroadcast(
                context,
                REQ_GEMINI_LIVE,
                geminiIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        return views
    }

    private fun resolveWeatherDrawable(weather: WeatherSnapshot): Int {
        val cond = weather.conditionText.lowercase()
        val emoji = weather.iconEmoji
        return when {
            cond.contains("thunder") || cond.contains("storm") || emoji.contains("⛈") -> R.drawable.ic_weather_storm
            cond.contains("snow") || cond.contains("flurr") || emoji.contains("❄") -> R.drawable.ic_weather_snow
            cond.contains("rain") || cond.contains("drizzle") || cond.contains("shower") ||
                emoji.contains("🌧") || emoji.contains("🌦") || emoji.contains("☔") -> R.drawable.ic_weather_rain
            cond.contains("partly") || cond.contains("mostly clear") || emoji.contains("⛅") -> R.drawable.ic_weather_partly_cloudy
            cond.contains("cloud") || cond.contains("fog") || cond.contains("mist") ||
                cond.contains("haze") || cond.contains("overcast") || emoji.contains("☁") || emoji.contains("🌫") -> R.drawable.ic_weather_cloud
            else -> R.drawable.ic_weather_sun
        }
    }

    private fun resolveContextDrawable(iconType: ContextIconType, weather: WeatherSnapshot?): Int =
        when (iconType) {
            ContextIconType.CALENDAR -> R.drawable.ic_calendar_event
            ContextIconType.NOTIFICATION -> R.drawable.ic_bell
            ContextIconType.WATCH -> R.drawable.ic_watch
            ContextIconType.BATTERY_LOW -> R.drawable.ic_battery_low
            ContextIconType.RAIN -> R.drawable.ic_weather_rain
            ContextIconType.WEATHER -> weather?.let { resolveWeatherDrawable(it) } ?: R.drawable.ic_weather_partly_cloudy
            ContextIconType.SLEEP -> R.drawable.ic_sleep_moon
            ContextIconType.ALERT -> R.drawable.ic_alert_badge
            ContextIconType.EARBUDS -> R.drawable.ic_earbuds
            ContextIconType.STEPS -> R.drawable.ic_steps
            ContextIconType.SPARKLE -> R.drawable.ic_gemini_live
        }

    private const val REQ_OPEN_APP = 100
    private const val REQ_NEXT_CARD = 101
    private const val REQ_JOIN_MEETING = 102
    private const val REQ_QUICK_CLEAR = 103
    private const val REQ_CHECK_ANCHOR = 104
    private const val REQ_QUICK_ADD = 105
    private const val REQ_GEMINI_LIVE = 106
    private const val REQ_PREV_CARD = 107
}
