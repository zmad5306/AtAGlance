package com.ataglance.widget.util

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Resolves the native Pixel Weather app first, with clean fallbacks to Google Weather
 * or web search when running on non-Pixel devices.
 */
object WeatherLauncher {

    private const val PIXEL_WEATHER_PACKAGE = "com.google.android.apps.weather"
    private const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"
    private const val ACCUWEATHER_PACKAGE = "com.accuweather.android"

    fun buildLaunchIntent(context: Context): Intent {
        val pm = context.packageManager

        // 1. Official Pixel Weather app (com.google.android.apps.weather)
        pm.getLaunchIntentForPackage(PIXEL_WEATHER_PACKAGE)?.let { intent ->
            return intent.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }

        // 2. Google App Weather surface fallback
        val googleWeatherIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("dynact://velour/weather/ProxyActivity")
        ).apply {
            setPackage(GOOGLE_APP_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (googleWeatherIntent.resolveActivity(pm) != null) {
            return googleWeatherIntent
        }

        // 3. AccuWeather fallback if installed
        pm.getLaunchIntentForPackage(ACCUWEATHER_PACKAGE)?.let { intent ->
            return intent.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }

        // 4. Web weather fallback
        return Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=weather")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
