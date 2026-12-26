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

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AtAGlanceWidgetRenderer.updateAllWidgets(context)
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
            ACTION_CYCLE_CARD, ACTION_NEXT_CARD -> {
                stepCard(context, delta = 1)
            }
            ACTION_PREV_CARD -> {
                stepCard(context, delta = -1)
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

    private fun stepCard(context: Context, delta: Int) {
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
                store.stepActiveCard(cards.size, delta)
                AtAGlanceWidgetRenderer.updateAllWidgets(context)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_CYCLE_CARD = "com.ataglance.widget.ACTION_CYCLE_CARD"
        const val ACTION_PREV_CARD = "com.ataglance.widget.ACTION_PREV_CARD"
        const val ACTION_NEXT_CARD = "com.ataglance.widget.ACTION_NEXT_CARD"
        const val ACTION_CHECK_ANCHOR = "com.ataglance.widget.ACTION_CHECK_ANCHOR"
        const val ACTION_LAUNCH_GEMINI_LIVE = "com.ataglance.widget.ACTION_LAUNCH_GEMINI_LIVE"
        const val ACTION_REFRESH = "com.ataglance.widget.ACTION_REFRESH"
    }
}
