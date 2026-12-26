package com.ataglance.widget.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Resolves the native Pixel Weather current-location forecast directly (avoiding the
 * Saved Locations list), with clean fallbacks to Google Weather or web search.
 */
object WeatherLauncher {

    private const val PIXEL_WEATHER_PACKAGE = "com.google.android.apps.weather"
    private const val ACTION_PIXEL_WEATHER_VIEW_LOCATION =
        "com.google.android.apps.weather.action.VIEW_LOCATION_EXTERNAL"
    private const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"
    private const val GOOGLE_WEATHER_EXPORTED_ACTIVITY =
        "com.google.android.apps.search.weather.WeatherExportedActivity"
    private const val ACCUWEATHER_PACKAGE = "com.accuweather.android"

    fun buildLaunchIntent(context: Context): Intent {
        val pm = context.packageManager

        // 1. Pixel Weather direct current-location gateway (opens forecast, not Saved Locations list)
        val viewLocationIntent = Intent(ACTION_PIXEL_WEATHER_VIEW_LOCATION).apply {
            setPackage(PIXEL_WEATHER_PACKAGE)
            addCategory(Intent.CATEGORY_DEFAULT)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (viewLocationIntent.resolveActivity(pm) != null) {
            return viewLocationIntent
        }

        // 2. Pixel Weather standard launcher fallback
        pm.getLaunchIntentForPackage(PIXEL_WEATHER_PACKAGE)?.let { intent ->
            return intent.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }

        // 3. Google Weather current-location exported entry point
        val googleExportedIntent = Intent().apply {
            component = ComponentName(GOOGLE_APP_PACKAGE, GOOGLE_WEATHER_EXPORTED_ACTIVITY)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (googleExportedIntent.resolveActivity(pm) != null) {
            return googleExportedIntent
        }

        // 4. Legacy Google App Weather surface fallback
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

        // 5. AccuWeather fallback if installed
        pm.getLaunchIntentForPackage(ACCUWEATHER_PACKAGE)?.let { intent ->
            return intent.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }

        // 6. Web weather fallback
        return Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=weather")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
