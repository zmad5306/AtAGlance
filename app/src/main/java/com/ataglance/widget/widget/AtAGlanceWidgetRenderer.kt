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
import com.ataglance.widget.domain.TaskSummaryCalculator
import com.ataglance.widget.domain.WidgetPriorityEngine
import com.ataglance.widget.model.NagStyle
import com.ataglance.widget.model.PlacementMode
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
        val tempPart = weather?.let { "${it.iconEmoji} ${it.displayTemp(settings.useFahrenheit)}" }
        val primaryLine = when (settings.placementMode) {
            PlacementMode.TOP_ROW -> {
                val datePart = today.format(dateFormatter)
                if (tempPart != null) "$datePart  ·  $tempPart" else datePart
            }
            PlacementMode.BELOW_PIXEL_DATE -> {
                if (weather != null) {
                    "${weather.iconEmoji} ${weather.displayTemp(settings.useFahrenheit)}  ·  ${weather.conditionText}"
                } else {
                    "AtAGlance Ready"
                }
            }
        }
        views.setTextViewText(R.id.widget_primary_line, primaryLine)

        // Tapping primary line opens the companion settings app
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        views.setOnClickPendingIntent(
            R.id.widget_primary_line,
            PendingIntent.getActivity(
                context,
                REQ_OPEN_APP,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        // 2. Contextual Priority Slot
        val cards = WidgetPriorityEngine.buildCards(snapshot, settings, nowEpochMs)
        val (activeCard, activeIdx) = WidgetPriorityEngine.selectActiveCard(cards, snapshot.activeCardIndex)

        views.setTextViewText(R.id.widget_context_text, "${activeCard.badgeEmoji} ${activeCard.text}")

        if (cards.size > 1) {
            views.setViewVisibility(R.id.widget_card_counter, View.VISIBLE)
            views.setTextViewText(R.id.widget_card_counter, "${activeIdx + 1}/${cards.size}")
        } else {
            views.setViewVisibility(R.id.widget_card_counter, View.GONE)
        }

        // Tapping the context line or counter cycles through active cards (Meeting -> Rain -> Bluetooth -> Weather)
        val cycleIntent = Intent(context, AtAGlanceWidgetProvider::class.java).apply {
            action = AtAGlanceWidgetProvider.ACTION_CYCLE_CARD
        }
        val cyclePendingIntent = PendingIntent.getBroadcast(
            context,
            REQ_CYCLE_CARD,
            cycleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_context_text, cyclePendingIntent)
        views.setOnClickPendingIntent(R.id.widget_card_counter, cyclePendingIntent)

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

        // 3. ADHD Tasks Nag Pill (hidden when 0 overdue and 0 due today)
        val counts = TaskSummaryCalculator.compute(snapshot.tasks, today)
        val showAnchor = DailyAnchorLogic.shouldShow(settings, today, nowTime)

        if (!counts.hasAlert && !showAnchor) {
            views.setViewVisibility(R.id.widget_pills_row, View.GONE)
        } else {
            views.setViewVisibility(R.id.widget_pills_row, View.VISIBLE)
        }

        if (counts.hasAlert) {
            views.setViewVisibility(R.id.widget_tasks_nag_container, View.VISIBLE)
            val parts = buildList {
                if (counts.overdue > 0) add("${counts.overdue} overdue")
                if (counts.dueToday > 0) add("${counts.dueToday} today")
            }
            views.setTextViewText(R.id.widget_tasks_nag_text, parts.joinToString(" · "))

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
                // Due-today only: warm calm amber pill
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

        // 4. Daily Anchor Pill (e.g. "○ Meds")
        if (showAnchor) {
            views.setViewVisibility(R.id.widget_anchor_pill, View.VISIBLE)
            views.setTextViewText(R.id.widget_anchor_pill, "○ ${settings.dailyAnchorLabel}")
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

        // 5. Right-side Circular Quick Actions (+ Brain Dump and Gemini Live)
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

    private const val REQ_OPEN_APP = 100
    private const val REQ_CYCLE_CARD = 101
    private const val REQ_JOIN_MEETING = 102
    private const val REQ_QUICK_CLEAR = 103
    private const val REQ_CHECK_ANCHOR = 104
    private const val REQ_QUICK_ADD = 105
    private const val REQ_GEMINI_LIVE = 106
}
