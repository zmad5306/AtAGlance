package com.ataglance.widget.util

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings

/**
 * Resolves native Pixel / Android apps for each widget tap target (Health/Fitbit,
 * Pixel Watch, LibrePods / Pixel Buds, YouTube Music, and Calendar/Outlook) so tapping
 * content opens the real app rather than AtAGlance widget settings.
 */
object WidgetAppLaunchers {

    private const val FITBIT_PACKAGE = "com.fitbit.FitbitMobile"
    private const val GOOGLE_FIT_PACKAGE = "com.google.android.apps.fitness"
    private const val HEALTH_CONNECT_PACKAGE = "com.google.android.apps.healthdata"
    private const val PIXEL_WATCH_PACKAGE = "com.google.android.apps.wear.companion"
    private const val PIXEL_BUDS_PACKAGE = "com.google.android.apps.wearables.maestro.companion"
    private const val LIBREPODS_PACKAGE = "me.kavishdevar.librepods"
    private const val YOUTUBE_MUSIC_PACKAGE = "com.google.android.apps.youtube.music"
    private const val OUTLOOK_PACKAGE = "com.microsoft.office.outlook"
    private const val GOOGLE_CALENDAR_PACKAGE = "com.google.android.calendar"

    private const val ACTION_HEALTH_HOME_SETTINGS = "android.health.connect.action.HEALTH_HOME_SETTINGS"

    fun buildHealthIntent(context: Context): Intent {
        val pm = context.packageManager

        // 1. Fitbit (Pixel Watch primary health companion)
        pm.getLaunchIntentForPackage(FITBIT_PACKAGE)?.let {
            return it.withWidgetLaunchFlags()
        }

        // 2. Google Fit
        pm.getLaunchIntentForPackage(GOOGLE_FIT_PACKAGE)?.let {
            return it.withWidgetLaunchFlags()
        }

        // 3. System Health Connect dashboard (Android 14+)
        val healthHomeIntent = Intent(ACTION_HEALTH_HOME_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (healthHomeIntent.resolveActivity(pm) != null) {
            return healthHomeIntent
        }

        // 4. Standalone Health Connect app fallback
        pm.getLaunchIntentForPackage(HEALTH_CONNECT_PACKAGE)?.let {
            return it.withWidgetLaunchFlags()
        }

        return Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildWatchIntent(context: Context): Intent {
        val pm = context.packageManager

        // 1. Pixel Watch companion app
        pm.getLaunchIntentForPackage(PIXEL_WATCH_PACKAGE)?.let {
            return it.withWidgetLaunchFlags()
        }

        // 2. Connected Devices / Bluetooth settings fallback
        return Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildAudioDeviceIntent(context: Context, preferLibrePods: Boolean = false): Intent {
        val pm = context.packageManager
        val ordered = if (preferLibrePods) {
            listOf(LIBREPODS_PACKAGE, PIXEL_BUDS_PACKAGE)
        } else {
            listOf(PIXEL_BUDS_PACKAGE, LIBREPODS_PACKAGE)
        }

        for (pkg in ordered) {
            pm.getLaunchIntentForPackage(pkg)?.let {
                return it.withWidgetLaunchFlags()
            }
        }

        return Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildYouTubeMusicIntent(context: Context): Intent {
        val pm = context.packageManager
        pm.getLaunchIntentForPackage(YOUTUBE_MUSIC_PACKAGE)?.let {
            return it.withWidgetLaunchFlags()
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildCalendarIntent(context: Context, preferOutlook: Boolean = true): Intent {
        val pm = context.packageManager

        val orderedPackages = if (preferOutlook) {
            listOf(OUTLOOK_PACKAGE, GOOGLE_CALENDAR_PACKAGE)
        } else {
            listOf(GOOGLE_CALENDAR_PACKAGE, OUTLOOK_PACKAGE)
        }

        for (pkg in orderedPackages) {
            pm.getLaunchIntentForPackage(pkg)?.let {
                return it.withWidgetLaunchFlags()
            }
        }

        val builder = CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
        ContentUris.appendId(builder, System.currentTimeMillis())
        return Intent(Intent.ACTION_VIEW, builder.build()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun Intent.withWidgetLaunchFlags(): Intent = apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
