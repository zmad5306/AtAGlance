package com.ataglance.widget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.SizeF
import android.util.TypedValue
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
import com.ataglance.widget.model.WeatherSnapshot
import com.ataglance.widget.model.WidgetSettings
import com.ataglance.widget.model.WidgetSnapshot
import com.ataglance.widget.ui.MainActivity
import com.ataglance.widget.ui.QuickBrainDumpActivity
import com.ataglance.widget.ui.QuickTaskClearActivity
import com.ataglance.widget.util.WeatherLauncher
import com.ataglance.widget.util.WidgetAppLaunchers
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

        val nowMs = System.currentTimeMillis()
        val today = LocalDate.now()
        val nowTime = LocalTime.now()

        val compactViews = buildRemoteViews(
            context = context,
            settings = settings,
            snapshot = snapshot,
            nowEpochMs = nowMs,
            today = today,
            nowTime = nowTime,
            compact = true
        )
        val fullViews = buildRemoteViews(
            context = context,
            settings = settings,
            snapshot = snapshot,
            nowEpochMs = nowMs,
            today = today,
            nowTime = nowTime,
            compact = false
        )
        val responsiveViews = RemoteViews(
            mapOf(
                SizeF(180f, 64f) to compactViews,
                SizeF(250f, 128f) to fullViews
            )
        )

        for (appWidgetId in ids) {
            manager.updateAppWidget(appWidgetId, responsiveViews)
        }
    }

    fun buildRemoteViews(
        context: Context,
        settings: WidgetSettings,
        snapshot: WidgetSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        today: LocalDate = LocalDate.now(),
        nowTime: LocalTime = LocalTime.now(),
        compact: Boolean = false
    ): RemoteViews {
        val layoutRes = if (compact) R.layout.widget_at_a_glance_compact else R.layout.widget_at_a_glance
        val views = RemoteViews(context.packageName, layoutRes)

        // 1. Zone 1 — Hero Weather & Date Header (always includes Day & Date)
        val weather = snapshot.weather
        val dateText = today.format(dateFormatter)
        if (weather != null) {
            views.setViewVisibility(R.id.widget_primary_icon, View.VISIBLE)
            views.setImageViewResource(R.id.widget_primary_icon, resolveWeatherDrawable(weather))
            views.setViewVisibility(R.id.widget_primary_temp, View.VISIBLE)
            views.setTextViewText(R.id.widget_primary_temp, weather.displayTemp(settings.useFahrenheit))

            val compactHiLo = weather.displayCompactHighLow(settings.useFahrenheit)
            views.setTextViewText(R.id.widget_primary_title, dateText)
            val sub = buildString {
                append(weather.conditionText)
                if (compactHiLo != null) {
                    append(" · ")
                    append(compactHiLo)
                }
            }
            views.setViewVisibility(R.id.widget_primary_subtitle, View.VISIBLE)
            views.setTextViewText(R.id.widget_primary_subtitle, sub)
        } else {
            views.setViewVisibility(R.id.widget_primary_icon, View.GONE)
            views.setViewVisibility(R.id.widget_primary_temp, View.GONE)
            views.setTextViewText(R.id.widget_primary_title, dateText)
            views.setViewVisibility(R.id.widget_primary_subtitle, View.VISIBLE)
            views.setTextViewText(R.id.widget_primary_subtitle, "Tap to configure")
        }

        // Companion settings fallback (used only for empty/unconfigured card; normal access is via long-press -> Reconfigure)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Native Pixel app launch PendingIntents for each domain
        val weatherPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_WEATHER,
            WeatherLauncher.buildLaunchIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val healthPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_HEALTH,
            WidgetAppLaunchers.buildHealthIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val watchPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_WATCH,
            WidgetAppLaunchers.buildWatchIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val validAudioDevice = snapshot.bluetoothDevices
            .firstOrNull { it.kind == BluetoothDeviceKind.AUDIO && it.batteryPercent in 0..100 }
        val airPods = snapshot.airPodsStatus?.takeIf { it.displayPercent != null }
        val preferLibrePods = airPods != null ||
            (validAudioDevice?.deviceName?.contains("pod", ignoreCase = true) == true)

        val audioPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_AUDIO,
            WidgetAppLaunchers.buildAudioDeviceIntent(context, preferLibrePods = preferLibrePods),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val youtubeMusicPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_YT_MUSIC,
            WidgetAppLaunchers.buildYouTubeMusicIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val calendarPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_CALENDAR,
            WidgetAppLaunchers.buildCalendarIntent(
                context = context,
                preferOutlook = settings.outlookOnlyCalendarFilter
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        views.setOnClickPendingIntent(R.id.widget_header_tap, weatherPendingIntent)

        // 2. Zone 2 — Priority Context Card + Prev/Next Pager
        val cards = WidgetPriorityEngine.buildCards(snapshot, settings, nowEpochMs)
        val (activeCard, activeIdx) = WidgetPriorityEngine.selectActiveCard(cards, snapshot.activeCardIndex)

        views.setInt(
            R.id.widget_context_row,
            "setBackgroundResource",
            if (activeCard.isUrgent) R.drawable.bg_context_card_urgent else R.drawable.bg_context_card
        )
        val contextHorizPadPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            if (activeCard.isUrgent) 10f else 2f,
            context.resources.displayMetrics
        ).toInt()
        val contextVertPadPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            if (activeCard.isUrgent) 6f else 4f,
            context.resources.displayMetrics
        ).toInt()
        views.setViewPadding(
            R.id.widget_context_row,
            contextHorizPadPx,
            contextVertPadPx,
            contextHorizPadPx,
            contextVertPadPx
        )
        views.setInt(
            R.id.widget_context_icon_badge,
            "setBackgroundResource",
            if (activeCard.isUrgent) R.drawable.bg_context_icon_badge_urgent else R.drawable.bg_context_icon_badge
        )
        views.setColor(
            R.id.widget_context_text,
            "setTextColor",
            if (activeCard.isUrgent) R.color.widget_text_urgent else R.color.widget_text_primary
        )

        val activeIconType = WidgetPriorityEngine.resolveIconType(activeCard)
        val contextIconRes = resolveContextDrawable(
            iconType = activeIconType,
            weather = weather
        )
        views.setImageViewResource(R.id.widget_context_icon, contextIconRes)

        val shouldForceSplit = activeIconType == ContextIconType.MUSIC || activeCard.id == "airpods_librepods"
        val splitParts = if (!compact && (shouldForceSplit || activeCard.text.length > 22)) {
            activeCard.text.split(" · ", limit = 2)
        } else {
            listOf(activeCard.text)
        }
        if (splitParts.size == 2 && splitParts[0].isNotBlank() && splitParts[1].isNotBlank()) {
            views.setTextViewText(R.id.widget_context_text, splitParts[0])
            views.setViewVisibility(R.id.widget_context_subtext, View.VISIBLE)
            views.setTextViewText(R.id.widget_context_subtext, splitParts[1])
            views.setColor(
                R.id.widget_context_subtext,
                "setTextColor",
                if (activeCard.isUrgent) R.color.widget_text_urgent else R.color.widget_text_secondary
            )
        } else {
            views.setTextViewText(R.id.widget_context_text, activeCard.text)
            views.setViewVisibility(R.id.widget_context_subtext, View.GONE)
        }

        // Tapping the context card opens the native app matching the card's topic
        val contextTapIntent = when (activeIconType) {
            ContextIconType.CALENDAR, ContextIconType.NOTIFICATION -> calendarPendingIntent
            ContextIconType.RAIN, ContextIconType.WEATHER -> weatherPendingIntent
            ContextIconType.SLEEP, ContextIconType.ALERT, ContextIconType.STEPS -> healthPendingIntent
            ContextIconType.WATCH, ContextIconType.BATTERY_LOW -> watchPendingIntent
            ContextIconType.EARBUDS -> audioPendingIntent
            ContextIconType.MUSIC -> youtubeMusicPendingIntent
            ContextIconType.SPARKLE -> openAppPendingIntent
        }
        views.setOnClickPendingIntent(R.id.widget_context_text_group, contextTapIntent)
        views.setOnClickPendingIntent(R.id.widget_context_icon_badge, contextTapIntent)

        val nextIntent = Intent(context, AtAGlanceWidgetProvider::class.java).apply {
            action = AtAGlanceWidgetProvider.ACTION_NEXT_CARD
        }
        val nextPendingIntent = PendingIntent.getBroadcast(
            context,
            REQ_NEXT_CARD,
            nextIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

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

        // Optional 1-tap Join Meeting CTA Pill
        if (!activeCard.actionLabel.isNullOrBlank() && !activeCard.actionUrl.isNullOrBlank()) {
            views.setViewVisibility(R.id.widget_join_chip, View.VISIBLE)
            views.setTextViewText(R.id.widget_join_chip, activeCard.actionLabel)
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

        // Quick Action Circular Buttons (present in both compact & full layouts)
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

        if (compact) {
            return views
        }

        // 3. Zone 3 — Full-Width Telemetry Bento Strip (Watch, AirPods/Buds, Sleep/SpO2, Steps)
        val validWatch = snapshot.bluetoothDevices
            .firstOrNull { it.kind == BluetoothDeviceKind.WATCH && it.batteryPercent in 0..100 }
        val audioPercent = airPods?.displayPercent ?: validAudioDevice?.batteryPercent
        val sleep = if (settings.showMorningSleepCard) {
            snapshot.sleepSummary?.takeIf { SleepCardFormatter.isFreshForStatChip(it, nowEpochMs) }
        } else {
            null
        }
        val steps = if (settings.showStepsCard) snapshot.stepProgress else null

        val showWatch = validWatch != null
        val showAudio = audioPercent != null
        val showSleep = sleep != null
        val showSteps = steps != null

        if (showWatch) {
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
            views.setColor(
                R.id.widget_chip_watch_text,
                "setTextColor",
                if (isLow) R.color.widget_chip_warn_text else R.color.widget_text_primary
            )
            views.setTextViewText(R.id.widget_chip_watch_text, "${validWatch.batteryPercent}%")
            views.setViewLayoutMargin(
                R.id.widget_chip_watch,
                RemoteViews.MARGIN_END,
                if (showAudio || showSleep || showSteps) 6f else 0f,
                TypedValue.COMPLEX_UNIT_DIP
            )
            views.setOnClickPendingIntent(R.id.widget_chip_watch, watchPendingIntent)
        } else {
            views.setViewVisibility(R.id.widget_chip_watch, View.GONE)
        }

        if (showAudio) {
            val isLowAudio = audioPercent <= 20
            views.setViewVisibility(R.id.widget_chip_audio, View.VISIBLE)
            views.setInt(
                R.id.widget_chip_audio,
                "setBackgroundResource",
                if (isLowAudio) R.drawable.bg_stat_chip_warn else R.drawable.bg_stat_chip
            )
            views.setImageViewResource(
                R.id.widget_chip_audio_icon,
                if (isLowAudio) R.drawable.ic_battery_low else R.drawable.ic_earbuds
            )
            views.setColor(
                R.id.widget_chip_audio_text,
                "setTextColor",
                if (isLowAudio) R.color.widget_chip_warn_text else R.color.widget_text_primary
            )
            views.setTextViewText(R.id.widget_chip_audio_text, "$audioPercent%")
            views.setViewLayoutMargin(
                R.id.widget_chip_audio,
                RemoteViews.MARGIN_END,
                if (showSleep || showSteps) 6f else 0f,
                TypedValue.COMPLEX_UNIT_DIP
            )
            views.setOnClickPendingIntent(R.id.widget_chip_audio, audioPendingIntent)
        } else {
            views.setViewVisibility(R.id.widget_chip_audio, View.GONE)
        }

        if (showSleep) {
            val isDip = sleep.hasLowSpO2Dip
            views.setViewVisibility(R.id.widget_chip_sleep, View.VISIBLE)
            views.setInt(
                R.id.widget_chip_sleep,
                "setBackgroundResource",
                if (isDip) R.drawable.bg_stat_chip_warn else R.drawable.bg_stat_chip
            )
            views.setImageViewResource(
                R.id.widget_chip_sleep_icon,
                if (isDip) R.drawable.ic_alert_badge else R.drawable.ic_sleep_moon
            )
            views.setColor(
                R.id.widget_chip_sleep_text,
                "setTextColor",
                if (isDip) R.color.widget_chip_warn_text else R.color.widget_text_primary
            )
            views.setTextViewText(
                R.id.widget_chip_sleep_text,
                SleepCardFormatter.formatCompactChip(sleep)
            )
            views.setViewLayoutMargin(
                R.id.widget_chip_sleep,
                RemoteViews.MARGIN_END,
                if (showSteps) 6f else 0f,
                TypedValue.COMPLEX_UNIT_DIP
            )
            views.setOnClickPendingIntent(R.id.widget_chip_sleep, healthPendingIntent)
        } else {
            views.setViewVisibility(R.id.widget_chip_sleep, View.GONE)
        }

        if (showSteps) {
            views.setViewVisibility(R.id.widget_chip_steps, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_chip_steps_text,
                StepFormatter.formatCompact(steps.stepsToday)
            )
            views.setOnClickPendingIntent(R.id.widget_chip_steps, healthPendingIntent)
        } else {
            views.setViewVisibility(R.id.widget_chip_steps, View.GONE)
        }

        views.setViewVisibility(
            R.id.widget_stats_row,
            if (showWatch || showAudio || showSleep || showSteps) View.VISIBLE else View.GONE
        )

        // 4. Zone 4 — Full-Width Bottom Action Dock (ADHD Tasks Nag Pill + Daily Anchor Pill)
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
            views.setViewVisibility(R.id.widget_tasks_nag_icon, View.VISIBLE)
            views.setImageViewResource(
                R.id.widget_tasks_nag_icon,
                if (counts.inbox > 0 && counts.overdue == 0) R.drawable.ic_inbox_tray else R.drawable.ic_tasks_dot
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
            views.setViewLayoutMargin(
                R.id.widget_anchor_pill,
                RemoteViews.MARGIN_START,
                if (counts.hasAlert) 7f else 0f,
                TypedValue.COMPLEX_UNIT_DIP
            )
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

        return views
    }

    internal fun resolveWeatherDrawable(weather: WeatherSnapshot): Int {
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

    internal fun resolveContextDrawable(iconType: ContextIconType, weather: WeatherSnapshot?): Int =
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
            ContextIconType.MUSIC -> R.drawable.ic_music_note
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
    private const val REQ_OPEN_WEATHER = 108
    private const val REQ_OPEN_HEALTH = 109
    private const val REQ_OPEN_WATCH = 110
    private const val REQ_OPEN_AUDIO = 111
    private const val REQ_OPEN_CALENDAR = 112
    private const val REQ_OPEN_YT_MUSIC = 113
}
