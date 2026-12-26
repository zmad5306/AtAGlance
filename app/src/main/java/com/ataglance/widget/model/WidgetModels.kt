package com.ataglance.widget.model

import kotlinx.serialization.Serializable

@Serializable
enum class PlacementMode {
    BELOW_PIXEL_DATE,
    TOP_ROW
}

@Serializable
enum class NagStyle {
    LAVA_BLOBS,
    BREATHING_GLOW,
    HIGH_CONTRAST
}

@Serializable
enum class WeatherProviderType {
    OPEN_METEO_FREE,
    GOOGLE_WEATHER_API
}

@Serializable
enum class BluetoothDeviceKind {
    WATCH,
    AUDIO,
    OTHER
}

@Serializable
enum class WatchAlertType {
    CHARGED_PUT_BACK_ON,
    DISCONNECTED_LEFT_BEHIND
}

@Serializable
data class WidgetSettings(
    val placementMode: PlacementMode = PlacementMode.BELOW_PIXEL_DATE,
    val nagStyle: NagStyle = NagStyle.LAVA_BLOBS,
    val showQuickAddButton: Boolean = true,
    val showGeminiLiveButton: Boolean = true,
    val useFahrenheit: Boolean = true,
    val weatherProvider: WeatherProviderType = WeatherProviderType.OPEN_METEO_FREE,
    val googleWeatherApiKey: String = "",
    val fallbackLatitude: Double = 37.7749,
    val fallbackLongitude: Double = -122.4194,
    val outlookOnlyCalendarFilter: Boolean = true,
    val googleTasksSignedIn: Boolean = false,
    val googleTasksAccountEmail: String = "",
    val googleTasksBearerToken: String = "",
    val googleTasksListId: String = "@default",
    val dailyAnchorEnabled: Boolean = true,
    val dailyAnchorLabel: String = "Meds",
    val dailyAnchorStartHour: Int = 6,
    val dailyAnchorEndHour: Int = 22,
    val dailyAnchorCompletedDate: String = "",
    val watchLowBatteryThreshold: Int = 25,
    val showWatchDisconnectedAlert: Boolean = true,
    val showMorningSleepCard: Boolean = true,
    val sleepRecapHoursAfterWake: Int = 4,
    val showStepsCard: Boolean = true,
    val dailyStepGoal: Int = 8000,
    val liveUpdatesEnabled: Boolean = true,
    val demoModeEnabled: Boolean = true
)

@Serializable
data class WeatherSnapshot(
    val temperatureF: Int,
    val highF: Int? = null,
    val lowF: Int? = null,
    val conditionText: String,
    val iconEmoji: String,
    val rainStartsInMinutes: Int? = null,
    val rainProbabilityPct: Int = 0,
    val updatedAtEpochMs: Long = 0L,
    val sourceLabel: String = "Open-Meteo"
) {
    fun displayTemp(useFahrenheit: Boolean): String {
        val value = if (useFahrenheit) temperatureF else fToC(temperatureF)
        return "$value°"
    }

    fun displayHighLow(useFahrenheit: Boolean): String? {
        if (highF == null || lowF == null) return null
        val h = if (useFahrenheit) highF else fToC(highF)
        val l = if (useFahrenheit) lowF else fToC(lowF)
        return "H $h° / L $l°"
    }

    fun displayCompactHighLow(useFahrenheit: Boolean): String? {
        if (highF == null || lowF == null) return null
        val h = if (useFahrenheit) highF else fToC(highF)
        val l = if (useFahrenheit) lowF else fToC(lowF)
        return "$h°/$l°"
    }

    private fun fToC(f: Int): Int = ((f - 32) * 5.0 / 9.0).toInt()
}

@Serializable
data class CalendarEventItem(
    val id: String,
    val title: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val location: String = "",
    val joinUrl: String? = null,
    val source: String = "Outlook"
)

@Serializable
data class TaskItem(
    val id: String,
    val title: String,
    /** ISO-8601 local date (yyyy-MM-dd), or empty for undated tasks. */
    val dueDateIso: String = "",
    val completed: Boolean = false,
    val syncedWithGoogle: Boolean = false,
    val isInboxDump: Boolean = false,
    val notes: String = "",
    val createdAtEpochMs: Long = 0L
)

@Serializable
data class TaskCounts(
    val overdue: Int = 0,
    val dueToday: Int = 0,
    val upcoming: Int = 0,
    val inbox: Int = 0
) {
    val hasAlert: Boolean get() = overdue > 0 || dueToday > 0 || inbox > 0
}

@Serializable
data class BluetoothBatteryInfo(
    val deviceName: String,
    val batteryPercent: Int,
    val kind: BluetoothDeviceKind = BluetoothDeviceKind.AUDIO,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class WatchStatusAlert(
    val type: WatchAlertType,
    val deviceName: String,
    val message: String,
    val postedAtEpochMs: Long,
    val notificationKey: String = ""
)

/**
 * Overnight sleep summary sourced from Health Connect (Pixel Watch / Fitbit),
 * highlighting sleep apnea-relevant metrics: duration, awakenings, SpO2 dips, and breathing rate.
 */
@Serializable
data class SleepQualitySummary(
    val totalSleepMinutes: Int,
    val awakeMinutes: Int = 0,
    val remMinutes: Int = 0,
    val deepMinutes: Int = 0,
    val awakeCount: Int = 0,
    val avgSpO2Pct: Int? = null,
    val minSpO2Pct: Int? = null,
    val avgRespiratoryRate: Double? = null,
    val wakeEpochMs: Long = 0L
) {
    val hasLowSpO2Dip: Boolean
        get() = (minSpO2Pct != null && minSpO2Pct < 90) || (avgSpO2Pct != null && avgSpO2Pct < 93)

    val isFragmentedOrShort: Boolean
        get() = totalSleepMinutes < 360 || awakeMinutes >= 45 || awakeCount >= 5

    val qualityLabel: String
        get() = when {
            hasLowSpO2Dip -> "Low SpO2 dip"
            isFragmentedOrShort -> "Restless night"
            totalSleepMinutes >= 420 -> "Restful"
            else -> "Fair"
        }

    fun formattedDuration(): String {
        val h = totalSleepMinutes / 60
        val m = totalSleepMinutes % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    fun formattedCompactDuration(): String {
        val h = totalSleepMinutes / 60
        val m = totalSleepMinutes % 60
        return when {
            h > 0 && m > 0 -> "${h}h${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }
}

@Serializable
data class StepProgressSnapshot(
    val stepsToday: Int,
    val goalSteps: Int = 8000,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class OutlookNotificationAlert(
    val key: String,
    val title: String,
    val subtitle: String,
    val joinUrl: String? = null,
    val postedAtEpochMs: Long
)

@Serializable
data class AirPodsBatteryStatus(
    val deviceName: String = "AirPods",
    val leftPercent: Int? = null,
    val rightPercent: Int? = null,
    val casePercent: Int? = null,
    val combinedPercent: Int? = null,
    val noiseControlMode: String? = null,
    val updatedAtEpochMs: Long = 0L,
    val notificationKey: String = ""
) {
    val displayPercent: Int?
        get() = listOfNotNull(leftPercent, rightPercent).minOrNull()
            ?: combinedPercent
            ?: casePercent

    val isLowBattery: Boolean
        get() = (displayPercent ?: 100) <= 20

    fun formatDetailLine(): String {
        val parts = mutableListOf<String>()
        if (leftPercent != null) parts += "L $leftPercent%"
        if (rightPercent != null) parts += "R $rightPercent%"
        if (casePercent != null) parts += "Case $casePercent%"
        if (parts.isEmpty() && combinedPercent != null) parts += "$combinedPercent%"
        return parts.joinToString(" · ")
    }
}

@Serializable
data class MediaPlaybackSnapshot(
    val packageName: String,
    val title: String,
    val artist: String = "",
    val isPlaying: Boolean = true,
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class WidgetSnapshot(
    val weather: WeatherSnapshot? = null,
    val nextEvent: CalendarEventItem? = null,
    val activeOutlookNotification: OutlookNotificationAlert? = null,
    val bluetoothDevices: List<BluetoothBatteryInfo> = emptyList(),
    val airPodsStatus: AirPodsBatteryStatus? = null,
    val activeMedia: MediaPlaybackSnapshot? = null,
    val watchAlert: WatchStatusAlert? = null,
    val sleepSummary: SleepQualitySummary? = null,
    val stepProgress: StepProgressSnapshot? = null,
    val tasks: List<TaskItem> = emptyList(),
    val activeCardIndex: Int = 0,
    val lastUpdatedEpochMs: Long = 0L
)

enum class ContextIconType {
    CALENDAR,
    NOTIFICATION,
    WATCH,
    BATTERY_LOW,
    RAIN,
    WEATHER,
    SLEEP,
    ALERT,
    EARBUDS,
    STEPS,
    MUSIC,
    SPARKLE
}

data class ContextCard(
    val id: String,
    val badgeEmoji: String,
    val text: String,
    val actionLabel: String? = null,
    val actionUrl: String? = null,
    val isUrgent: Boolean = false,
    val iconType: ContextIconType = ContextIconType.SPARKLE
)
