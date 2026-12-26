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
    val googleTasksBearerToken: String = "",
    val googleTasksListId: String = "@default",
    val dailyAnchorEnabled: Boolean = true,
    val dailyAnchorLabel: String = "Meds",
    val dailyAnchorStartHour: Int = 6,
    val dailyAnchorEndHour: Int = 22,
    val dailyAnchorCompletedDate: String = "",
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
    val syncedWithGoogle: Boolean = false
)

@Serializable
data class TaskCounts(
    val overdue: Int = 0,
    val dueToday: Int = 0,
    val upcoming: Int = 0
) {
    val hasAlert: Boolean get() = overdue > 0 || dueToday > 0
}

@Serializable
data class BluetoothBatteryInfo(
    val deviceName: String,
    val batteryPercent: Int,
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
data class WidgetSnapshot(
    val weather: WeatherSnapshot? = null,
    val nextEvent: CalendarEventItem? = null,
    val activeOutlookNotification: OutlookNotificationAlert? = null,
    val bluetoothDevice: BluetoothBatteryInfo? = null,
    val tasks: List<TaskItem> = emptyList(),
    val activeCardIndex: Int = 0,
    val lastUpdatedEpochMs: Long = 0L
)

data class ContextCard(
    val id: String,
    val badgeEmoji: String,
    val text: String,
    val actionLabel: String? = null,
    val actionUrl: String? = null,
    val isUrgent: Boolean = false
)
