package com.ataglance.widget.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ataglance.widget.model.AirPodsBatteryStatus
import com.ataglance.widget.model.BluetoothBatteryInfo
import com.ataglance.widget.model.BluetoothDeviceKind
import com.ataglance.widget.model.CalendarEventItem
import com.ataglance.widget.model.MediaPlaybackSnapshot
import com.ataglance.widget.model.OutlookNotificationAlert
import com.ataglance.widget.model.SleepQualitySummary
import com.ataglance.widget.model.StepProgressSnapshot
import com.ataglance.widget.model.TaskItem
import com.ataglance.widget.model.WatchStatusAlert
import com.ataglance.widget.model.WeatherSnapshot
import com.ataglance.widget.model.WidgetSettings
import com.ataglance.widget.model.WidgetSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.UUID

private val Context.atAGlanceDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "at_a_glance_store"
)

class WidgetStateStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val settingsKey = stringPreferencesKey("widget_settings_json")
    private val snapshotKey = stringPreferencesKey("widget_snapshot_json")

    val settingsFlow: Flow<WidgetSettings> = context.atAGlanceDataStore.data.map { prefs ->
        prefs[settingsKey]?.let { raw ->
            runCatching { json.decodeFromString<WidgetSettings>(raw) }.getOrNull()
        } ?: WidgetSettings()
    }

    val snapshotFlow: Flow<WidgetSnapshot> = context.atAGlanceDataStore.data.map { prefs ->
        prefs[snapshotKey]?.let { raw ->
            runCatching { json.decodeFromString<WidgetSnapshot>(raw) }.getOrNull()
        } ?: WidgetSnapshot()
    }

    suspend fun getSettings(): WidgetSettings = settingsFlow.first()

    suspend fun getSnapshot(): WidgetSnapshot = snapshotFlow.first()

    suspend fun updateSettings(transform: (WidgetSettings) -> WidgetSettings): WidgetSettings {
        var updated = WidgetSettings()
        context.atAGlanceDataStore.edit { prefs ->
            val current = prefs[settingsKey]?.let {
                runCatching { json.decodeFromString<WidgetSettings>(it) }.getOrNull()
            } ?: WidgetSettings()
            updated = transform(current)
            prefs[settingsKey] = json.encodeToString(updated)
        }
        return updated
    }

    suspend fun updateSnapshot(transform: (WidgetSnapshot) -> WidgetSnapshot): WidgetSnapshot {
        var updated = WidgetSnapshot()
        context.atAGlanceDataStore.edit { prefs ->
            val current = prefs[snapshotKey]?.let {
                runCatching { json.decodeFromString<WidgetSnapshot>(it) }.getOrNull()
            } ?: WidgetSnapshot()
            updated = transform(current)
            prefs[snapshotKey] = json.encodeToString(updated)
        }
        return updated
    }

    suspend fun addLocalTask(
        title: String,
        dueDateIso: String = LocalDate.now().toString(),
        isInboxDump: Boolean = false,
        notes: String = ""
    ): TaskItem {
        val prefix = if (isInboxDump) "inbox_" else "local_"
        val item = TaskItem(
            id = "$prefix${UUID.randomUUID()}",
            title = title.trim(),
            dueDateIso = if (isInboxDump) "" else dueDateIso,
            completed = false,
            syncedWithGoogle = false,
            isInboxDump = isInboxDump,
            notes = notes.trim(),
            createdAtEpochMs = System.currentTimeMillis()
        )
        updateSnapshot { snap ->
            snap.copy(
                tasks = listOf(item) + snap.tasks,
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }
        return item
    }

    suspend fun triageInboxDump(
        taskId: String,
        dueDateIso: String,
        syncedReplacement: TaskItem? = null
    ) {
        updateSnapshot { snap ->
            val updatedTasks = snap.tasks.map { task ->
                if (task.id == taskId) {
                    syncedReplacement ?: task.copy(
                        dueDateIso = dueDateIso,
                        isInboxDump = false,
                        completed = false
                    )
                } else {
                    task
                }
            }
            snap.copy(
                tasks = updatedTasks,
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun deleteTask(taskId: String) {
        updateSnapshot { snap ->
            snap.copy(
                tasks = snap.tasks.filterNot { it.id == taskId },
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun toggleTaskCompleted(taskId: String): TaskItem? {
        var toggled: TaskItem? = null
        updateSnapshot { snap ->
            val newTasks = snap.tasks.map { t ->
                if (t.id == taskId) {
                    val updated = t.copy(completed = !t.completed)
                    toggled = updated
                    updated
                } else {
                    t
                }
            }
            snap.copy(
                tasks = newTasks,
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }
        return toggled
    }

    suspend fun markDailyAnchorDone(today: LocalDate = LocalDate.now()) {
        updateSettings { it.copy(dailyAnchorCompletedDate = today.toString()) }
    }

    suspend fun resetDailyAnchor() {
        updateSettings { it.copy(dailyAnchorCompletedDate = "") }
    }

    suspend fun cycleActiveCard(totalCards: Int) {
        stepActiveCard(totalCards, delta = 1)
    }

    suspend fun stepActiveCard(totalCards: Int, delta: Int) {
        if (totalCards <= 1) return
        updateSnapshot { snap ->
            val current = ((snap.activeCardIndex % totalCards) + totalCards) % totalCards
            val next = ((current + delta) % totalCards + totalCards) % totalCards
            snap.copy(activeCardIndex = next)
        }
    }

    suspend fun saveOutlookNotification(alert: OutlookNotificationAlert?) {
        updateSnapshot { snap ->
            snap.copy(
                activeOutlookNotification = alert,
                activeCardIndex = 0,
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun saveBluetoothDevices(devices: List<BluetoothBatteryInfo>) {
        updateSnapshot { snap ->
            snap.copy(
                bluetoothDevices = devices,
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun saveWatchAlert(alert: WatchStatusAlert?) {
        updateSnapshot { snap ->
            snap.copy(
                watchAlert = alert,
                activeCardIndex = if (alert != null) 0 else snap.activeCardIndex,
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun saveAirPodsStatus(status: AirPodsBatteryStatus?) {
        updateSnapshot { snap ->
            snap.copy(
                airPodsStatus = status,
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun saveActiveMedia(media: MediaPlaybackSnapshot?) {
        updateSnapshot { snap ->
            val wasPlaying = snap.activeMedia?.isPlaying == true
            val isNowPlaying = media?.isPlaying == true
            snap.copy(
                activeMedia = media,
                activeCardIndex = if (!wasPlaying && isNowPlaying) 0 else snap.activeCardIndex,
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
        }
    }

    /**
     * Generates a realistic demo snapshot matching the 4x2 Pixel Launcher design,
     * including Pixel Watch battery, overnight sleep apnea metrics, steps, overdue tasks,
     * and untriaged brain-dump inbox items.
     */
    fun buildDemoSnapshot(nowEpochMs: Long = System.currentTimeMillis()): WidgetSnapshot {
        val today = LocalDate.now()
        val yesterday = today.minusDays(1).toString()
        val twoDaysAgo = today.minusDays(2).toString()
        val todayIso = today.toString()

        return WidgetSnapshot(
            weather = WeatherSnapshot(
                temperatureF = 68,
                highF = 72,
                lowF = 55,
                conditionText = "Partly Cloudy",
                iconEmoji = "⛅",
                rainStartsInMinutes = 35,
                rainProbabilityPct = 65,
                updatedAtEpochMs = nowEpochMs,
                sourceLabel = "Demo"
            ),
            nextEvent = CalendarEventItem(
                id = "demo_sync",
                title = "Design Sync",
                startEpochMs = nowEpochMs + 12 * 60_000L,
                endEpochMs = nowEpochMs + 42 * 60_000L,
                location = "Microsoft Teams",
                joinUrl = "https://teams.microsoft.com/l/meetup-join/demo",
                source = "Outlook"
            ),
            bluetoothDevices = listOf(
                BluetoothBatteryInfo(
                    deviceName = "Pixel Watch",
                    batteryPercent = 74,
                    kind = BluetoothDeviceKind.WATCH,
                    updatedAtEpochMs = nowEpochMs
                ),
                BluetoothBatteryInfo(
                    deviceName = "AirPods Pro",
                    batteryPercent = 88,
                    kind = BluetoothDeviceKind.AUDIO,
                    updatedAtEpochMs = nowEpochMs
                )
            ),
            airPodsStatus = AirPodsBatteryStatus(
                deviceName = "AirPods Pro",
                leftPercent = 92,
                rightPercent = 88,
                casePercent = 74,
                noiseControlMode = "ANC",
                updatedAtEpochMs = nowEpochMs
            ),
            activeMedia = MediaPlaybackSnapshot(
                packageName = "com.google.android.apps.youtube.music",
                title = "Midnight City",
                artist = "M83",
                isPlaying = true,
                updatedAtEpochMs = nowEpochMs
            ),
            sleepSummary = SleepQualitySummary(
                totalSleepMinutes = 438, // 7h 18m
                awakeMinutes = 24,
                remMinutes = 98,
                deepMinutes = 82,
                awakeCount = 2,
                avgSpO2Pct = 95,
                minSpO2Pct = 91,
                avgRespiratoryRate = 14.8,
                wakeEpochMs = nowEpochMs - 90 * 60_000L
            ),
            stepProgress = StepProgressSnapshot(
                stepsToday = 4620,
                goalSteps = 8000,
                updatedAtEpochMs = nowEpochMs
            ),
            tasks = listOf(
                TaskItem("demo_1", "Submit Q4 expense report", twoDaysAgo, completed = false),
                TaskItem("demo_2", "Renew car registration", yesterday, completed = false),
                TaskItem("demo_3", "Reply to insurance email", yesterday, completed = false),
                TaskItem("demo_4", "Pick up prescription", todayIso, completed = false),
                TaskItem(
                    id = "demo_dump_1",
                    title = "Ask dentist about nightguard adjustment",
                    dueDateIso = "",
                    completed = false,
                    isInboxDump = true,
                    createdAtEpochMs = nowEpochMs - 45 * 60_000L
                ),
                TaskItem(
                    id = "demo_dump_2",
                    title = "Order CPAP mask cushion replacement",
                    dueDateIso = "",
                    completed = false,
                    isInboxDump = true,
                    createdAtEpochMs = nowEpochMs - 15 * 60_000L
                )
            ),
            activeCardIndex = 0,
            lastUpdatedEpochMs = nowEpochMs
        )
    }

    suspend fun ensureSeededDemoTasksIfEmpty() {
        val settings = getSettings()
        val snap = getSnapshot()
        if (settings.demoModeEnabled && snap.tasks.isEmpty() && snap.weather == null) {
            updateSnapshot { buildDemoSnapshot() }
        }
    }
}
