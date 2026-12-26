package com.ataglance.widget.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ataglance.widget.data.WidgetStateStore
import com.ataglance.widget.data.bluetooth.BluetoothBatteryRepository
import com.ataglance.widget.data.calendar.OutlookCalendarRepository
import com.ataglance.widget.data.health.HealthConnectRepository
import com.ataglance.widget.data.tasks.GoogleTasksRepository
import com.ataglance.widget.data.weather.WeatherRepository
import com.ataglance.widget.widget.AtAGlanceWidgetRenderer
import java.util.concurrent.TimeUnit

class WidgetRefreshWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val store = WidgetStateStore(applicationContext)
        val settings = store.getSettings()
        val now = System.currentTimeMillis()

        if (settings.demoModeEnabled) {
            val current = store.getSnapshot()
            if (current.weather == null && current.tasks.isEmpty()) {
                store.updateSnapshot { store.buildDemoSnapshot(now) }
            }
            AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
            return Result.success()
        }

        val weather = WeatherRepository(applicationContext).fetchWeather(settings)
        val nextEvent = OutlookCalendarRepository(applicationContext).fetchNextEvent(settings, now)
        val remoteTasks = GoogleTasksRepository(applicationContext).fetchRemoteTasks(settings)
        val bluetoothRepo = BluetoothBatteryRepository(applicationContext)
        val bluetoothDevices = bluetoothRepo.readConnectedDevices()
        val watchConnectedNow = bluetoothRepo.isAnyWatchConnected() ||
            bluetoothDevices.any { it.kind == com.ataglance.widget.model.BluetoothDeviceKind.WATCH }
        val healthRepo = HealthConnectRepository(applicationContext)
        val sleepSummary = healthRepo.fetchLatestSleepSummary()
        val stepProgress = healthRepo.fetchTodaySteps(settings)

        store.updateSnapshot { current ->
            val mergedTasks = if (remoteTasks != null) {
                val unsyncedLocal = current.tasks.filter {
                    (!it.syncedWithGoogle || it.isInboxDump) && !it.id.startsWith("demo_")
                }
                unsyncedLocal + remoteTasks
            } else {
                current.tasks.filter { !it.id.startsWith("demo_") }
            }

            val freshMedia = current.activeMedia?.takeIf {
                it.isPlaying && (now - it.updatedAtEpochMs) in 0..(4 * 3_600_000L)
            }
            val freshAirPods = current.airPodsStatus?.takeIf {
                (now - it.updatedAtEpochMs) in 0..(6 * 3_600_000L)
            }
            val cleanedWatchAlert = if (
                watchConnectedNow &&
                current.watchAlert?.type == com.ataglance.widget.model.WatchAlertType.DISCONNECTED_LEFT_BEHIND
            ) {
                null
            } else {
                current.watchAlert
            }

            current.copy(
                weather = weather ?: current.weather?.takeUnless { it.sourceLabel == "Demo" },
                nextEvent = nextEvent,
                bluetoothDevices = bluetoothDevices,
                airPodsStatus = freshAirPods,
                activeMedia = freshMedia,
                watchAlert = cleanedWatchAlert,
                sleepSummary = sleepSummary ?: current.sleepSummary,
                stepProgress = stepProgress ?: current.stepProgress,
                tasks = mergedTasks,
                lastUpdatedEpochMs = now
            )
        }

        AtAGlanceWidgetRenderer.updateAllWidgets(applicationContext)
        return Result.success()
    }
}

object WidgetRefreshScheduler {
    private const val PERIODIC_WORK_NAME = "at_a_glance_periodic_refresh"
    private const val IMMEDIATE_WORK_NAME = "at_a_glance_immediate_refresh"

    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun triggerImmediate(context: Context) {
        val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
