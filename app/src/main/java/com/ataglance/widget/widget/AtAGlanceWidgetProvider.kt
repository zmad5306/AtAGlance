package com.ataglance.widget.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.ataglance.widget.data.WidgetStateStore
import com.ataglance.widget.domain.WidgetPriorityEngine
import com.ataglance.widget.util.GeminiLiveLauncher
import com.ataglance.widget.worker.WidgetRefreshScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AtAGlanceWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetRefreshScheduler.schedulePeriodic(context)
        WidgetRefreshScheduler.triggerImmediate(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AtAGlanceWidgetRenderer.updateAllWidgets(context)
                WidgetRefreshScheduler.triggerImmediate(context)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_LAUNCH_GEMINI_LIVE -> {
                GeminiLiveLauncher.launch(context)
            }
            ACTION_CYCLE_CARD -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val store = WidgetStateStore(context)
                        val settings = store.getSettings()
                        val snapshot = store.getSnapshot()
                        val cards = WidgetPriorityEngine.buildCards(
                            snapshot = snapshot,
                            settings = settings,
                            nowEpochMs = System.currentTimeMillis()
                        )
                        store.cycleActiveCard(cards.size)
                        AtAGlanceWidgetRenderer.updateAllWidgets(context)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ACTION_CHECK_ANCHOR -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val store = WidgetStateStore(context)
                        store.markDailyAnchorDone()
                        AtAGlanceWidgetRenderer.updateAllWidgets(context)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ACTION_REFRESH -> {
                WidgetRefreshScheduler.triggerImmediate(context)
            }
        }
    }

    companion object {
        const val ACTION_CYCLE_CARD = "com.ataglance.widget.ACTION_CYCLE_CARD"
        const val ACTION_CHECK_ANCHOR = "com.ataglance.widget.ACTION_CHECK_ANCHOR"
        const val ACTION_LAUNCH_GEMINI_LIVE = "com.ataglance.widget.ACTION_LAUNCH_GEMINI_LIVE"
        const val ACTION_REFRESH = "com.ataglance.widget.ACTION_REFRESH"
    }
}
