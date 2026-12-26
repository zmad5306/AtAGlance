package com.ataglance.widget.data.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.ataglance.widget.model.WeatherProviderType
import com.ataglance.widget.model.WeatherSnapshot
import com.ataglance.widget.model.WidgetSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

internal object OpenMeteoRainResolver {
    fun resolveUpcomingRain(
        currentTimeIso: String?,
        hourlyTimes: List<String>,
        hourlyPrecipProbs: List<Int>,
        currentPrecipPct: Int,
        wmoCode: Int
    ): Pair<Int?, Int> {
        if (currentPrecipPct >= 50 || wmoCode in 51..99) {
            val effectiveProb = if (wmoCode in 51..99) maxOf(currentPrecipPct, 80) else currentPrecipPct
            return 0 to effectiveProb
        }

        val currentDateTime = currentTimeIso?.takeIf { it.isNotBlank() }?.let {
            runCatching { LocalDateTime.parse(it) }.getOrNull()
        }

        val count = minOf(hourlyTimes.size, hourlyPrecipProbs.size)
        if (currentDateTime != null && count > 0) {
            var checked = 0
            for (i in 0 until count) {
                val slotTime = runCatching { LocalDateTime.parse(hourlyTimes[i]) }.getOrNull() ?: continue
                val minsAhead = Duration.between(currentDateTime, slotTime).toMinutes()
                if (minsAhead <= 0L) continue
                checked++
                val pct = hourlyPrecipProbs[i]
                if (pct >= 45) {
                    return minsAhead.toInt() to pct
                }
                if (checked >= 3) break
            }
            return null to currentPrecipPct
        }

        val limit = minOf(3, hourlyPrecipProbs.size)
        for (i in 0 until limit) {
            val pct = hourlyPrecipProbs[i]
            if (pct >= 45) {
                return ((i + 1) * 45) to pct
            }
        }
        return null to currentPrecipPct
    }
}

class WeatherRepository(
    private val context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) {

    suspend fun fetchWeather(settings: WidgetSettings): WeatherSnapshot? = withContext(Dispatchers.IO) {
        val (lat, lon) = resolveCoordinates(settings)
        return@withContext when {
            settings.weatherProvider == WeatherProviderType.GOOGLE_WEATHER_API &&
                settings.googleWeatherApiKey.isNotBlank() -> {
                fetchFromGoogleWeather(lat, lon, settings.googleWeatherApiKey.trim())
                    ?: fetchFromOpenMeteo(lat, lon)
            }
            else -> fetchFromOpenMeteo(lat, lon)
        }
    }

    @SuppressLint("MissingPermission")
    private fun resolveCoordinates(settings: WidgetSettings): Pair<Double, Double> {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return settings.fallbackLatitude to settings.fallbackLongitude

        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return settings.fallbackLatitude to settings.fallbackLongitude

        val providers = listOf(
            LocationManager.FUSED_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER
        )
        val bestLocation = providers
            .mapNotNull { provider -> runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.time }

        return if (bestLocation != null) {
            bestLocation.latitude to bestLocation.longitude
        } else {
            settings.fallbackLatitude to settings.fallbackLongitude
        }
    }

    /**
     * Fetches current conditions + next-hours precipitation outlook from Google Maps Platform Weather API.
     */
    private fun fetchFromGoogleWeather(lat: Double, lon: Double, apiKey: String): WeatherSnapshot? {
        return runCatching {
            val currentUrl =
                "https://weather.googleapis.com/v1/currentConditions:lookup" +
                    "?key=$apiKey&location.latitude=$lat&location.longitude=$lon&unitsSystem=IMPERIAL"
            val currentReq = Request.Builder().url(currentUrl).get().build()
            val currentJson = client.newCall(currentReq).execute().use { resp ->
                if (!resp.isSuccessful) return null
                JSONObject(resp.body?.string().orEmpty())
            }

            val tempF = currentJson.optJSONObject("temperature")?.optDouble("degrees")?.roundToInt()
                ?: return null
            val conditionObj = currentJson.optJSONObject("weatherCondition")
            val conditionType = conditionObj?.optString("type").orEmpty()
            val conditionDesc = conditionObj?.optJSONObject("description")?.optString("text")
                ?.takeIf { it.isNotBlank() } ?: formatGoogleCondition(conditionType)

            val history = currentJson.optJSONObject("currentConditionsHistory")
            val maxF = history?.optJSONObject("maxTemperature")?.optDouble("degrees")?.roundToInt()
            val minF = history?.optJSONObject("minTemperature")?.optDouble("degrees")?.roundToInt()
            val currentPrecipPct = currentJson.optJSONObject("precipitation")
                ?.optJSONObject("probability")
                ?.optInt("percent", 0) ?: 0

            // Optional next-2h rain check
            var rainStartsInMinutes: Int? = if (currentPrecipPct >= 50) 0 else null
            var rainProb = currentPrecipPct
            if (rainStartsInMinutes == null) {
                val hourlyUrl =
                    "https://weather.googleapis.com/v1/forecast/hours:lookup" +
                        "?key=$apiKey&location.latitude=$lat&location.longitude=$lon&hours=3&unitsSystem=IMPERIAL"
                runCatching {
                    client.newCall(Request.Builder().url(hourlyUrl).get().build()).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val hourlyJson = JSONObject(resp.body?.string().orEmpty())
                            val hours = hourlyJson.optJSONArray("forecastHours")
                            if (hours != null) {
                                for (i in 0 until hours.length()) {
                                    val hour = hours.optJSONObject(i) ?: continue
                                    val pct = hour.optJSONObject("precipitation")
                                        ?.optJSONObject("probability")
                                        ?.optInt("percent", 0) ?: 0
                                    if (pct >= 45) {
                                        rainStartsInMinutes = (i + 1) * 45
                                        rainProb = pct
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
            }

            WeatherSnapshot(
                temperatureF = tempF,
                highF = maxF,
                lowF = minF,
                conditionText = conditionDesc,
                iconEmoji = mapGoogleConditionEmoji(conditionType),
                rainStartsInMinutes = rainStartsInMinutes,
                rainProbabilityPct = rainProb,
                updatedAtEpochMs = System.currentTimeMillis(),
                sourceLabel = "Google Weather"
            )
        }.getOrNull()
    }

    /**
     * Zero-key Open-Meteo weather provider so live weather works immediately out of the box.
     */
    private fun fetchFromOpenMeteo(lat: Double, lon: Double): WeatherSnapshot? {
        return runCatching {
            val url =
                "https://api.open-meteo.com/v1/forecast" +
                    "?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,weather_code,precipitation_probability" +
                    "&hourly=precipitation_probability" +
                    "&daily=temperature_2m_max,temperature_2m_min" +
                    "&temperature_unit=fahrenheit&forecast_days=2&timezone=auto"
            val req = Request.Builder().url(url).get().build()
            val root = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                JSONObject(resp.body?.string().orEmpty())
            }

            val current = root.optJSONObject("current") ?: return null
            val tempF = current.optDouble("temperature_2m").roundToInt()
            val wmoCode = current.optInt("weather_code", 0)
            val currentPrecip = current.optInt("precipitation_probability", 0)
            val currentTimeIso = current.optString("time")

            val daily = root.optJSONObject("daily")
            val maxF = daily?.optJSONArray("temperature_2m_max")?.optDouble(0)?.takeIf { !it.isNaN() }?.roundToInt()
            val minF = daily?.optJSONArray("temperature_2m_min")?.optDouble(0)?.takeIf { !it.isNaN() }?.roundToInt()

            val hourlyObj = root.optJSONObject("hourly")
            val hourlyTimeArr = hourlyObj?.optJSONArray("time")
            val hourlyProbArr = hourlyObj?.optJSONArray("precipitation_probability")
            val hourlyTimes = buildList {
                if (hourlyTimeArr != null) {
                    for (i in 0 until hourlyTimeArr.length()) {
                        add(hourlyTimeArr.optString(i))
                    }
                }
            }
            val hourlyProbs = buildList {
                if (hourlyProbArr != null) {
                    for (i in 0 until hourlyProbArr.length()) {
                        add(hourlyProbArr.optInt(i, 0))
                    }
                }
            }

            val (rainStartsInMinutes, rainProb) = OpenMeteoRainResolver.resolveUpcomingRain(
                currentTimeIso = currentTimeIso,
                hourlyTimes = hourlyTimes,
                hourlyPrecipProbs = hourlyProbs,
                currentPrecipPct = currentPrecip,
                wmoCode = wmoCode
            )

            val (desc, emoji) = mapWmoCode(wmoCode)
            WeatherSnapshot(
                temperatureF = tempF,
                highF = maxF,
                lowF = minF,
                conditionText = desc,
                iconEmoji = emoji,
                rainStartsInMinutes = rainStartsInMinutes,
                rainProbabilityPct = rainProb,
                updatedAtEpochMs = System.currentTimeMillis(),
                sourceLabel = "Open-Meteo"
            )
        }.getOrNull()
    }

    private fun formatGoogleCondition(type: String): String {
        if (type.isBlank()) return "Clear"
        return type.lowercase().split("_").joinToString(" ") { part ->
            part.replaceFirstChar { it.uppercase() }
        }
    }

    private fun mapGoogleConditionEmoji(type: String): String = when {
        type.contains("THUNDER") -> "⛈️"
        type.contains("SNOW") || type.contains("FLURR") -> "❄️"
        type.contains("RAIN") || type.contains("SHOWER") || type.contains("DRIZZLE") -> "🌧️"
        type.contains("FOG") || type.contains("MIST") || type.contains("HAZE") -> "🌫️"
        type.contains("PARTLY") || type.contains("MOSTLY_CLEAR") -> "⛅"
        type.contains("CLOUD") || type.contains("OVERCAST") -> "☁️"
        else -> "☀️"
    }

    private fun mapWmoCode(code: Int): Pair<String, String> = when (code) {
        0 -> "Clear" to "☀️"
        1, 2 -> "Partly Cloudy" to "⛅"
        3 -> "Cloudy" to "☁️"
        45, 48 -> "Foggy" to "🌫️"
        51, 53, 55, 56, 57 -> "Drizzle" to "🌦️"
        61, 63, 65, 66, 67, 80, 81, 82 -> "Rain" to "🌧️"
        71, 73, 75, 77, 85, 86 -> "Snow" to "❄️"
        95, 96, 99 -> "Thunderstorm" to "⛈️"
        else -> "Clear" to "☀️"
    }
}
