package com.ataglance.widget.widget

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.ataglance.widget.ui.MainActivity
import com.ataglance.widget.util.WeatherLauncher
import com.ataglance.widget.util.WidgetAppLaunchers

/**
 * Invisible foreground trampoline Activity used as the PendingIntentTemplate target for the
 * widget's auto-rotating AdapterViewFlipper carousel. Using an Activity template ensures taps
 * on any carousel slide open the target native app immediately without hitting Android 14+
 * Background Activity Launch (BAL) restrictions.
 */
class WidgetTapRouterActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val target = intent?.getStringExtra(EXTRA_TARGET) ?: TARGET_APP
        val joinUrl = intent?.getStringExtra(EXTRA_JOIN_URL)
        val preferOutlook = intent?.getBooleanExtra(EXTRA_PREFER_OUTLOOK, true) ?: true
        val preferLibrePods = intent?.getBooleanExtra(EXTRA_PREFER_LIBREPODS, false) ?: false

        val launchIntent = when (target) {
            TARGET_JOIN_URL -> {
                if (!joinUrl.isNullOrBlank()) {
                    Intent(Intent.ACTION_VIEW, Uri.parse(joinUrl)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                } else {
                    WidgetAppLaunchers.buildCalendarIntent(this, preferOutlook = preferOutlook)
                }
            }
            TARGET_CALENDAR -> WidgetAppLaunchers.buildCalendarIntent(this, preferOutlook = preferOutlook)
            TARGET_WEATHER -> WeatherLauncher.buildLaunchIntent(this)
            TARGET_HEALTH -> WidgetAppLaunchers.buildHealthIntent(this)
            TARGET_WATCH -> WidgetAppLaunchers.buildWatchIntent(this)
            TARGET_AUDIO -> WidgetAppLaunchers.buildAudioDeviceIntent(this, preferLibrePods = preferLibrePods)
            TARGET_YT_MUSIC -> WidgetAppLaunchers.buildYouTubeMusicIntent(this)
            else -> Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }

        runCatching { startActivity(launchIntent) }
        finish()
    }

    companion object {
        const val EXTRA_TARGET = "extra_target"
        const val EXTRA_JOIN_URL = "extra_join_url"
        const val EXTRA_PREFER_OUTLOOK = "extra_prefer_outlook"
        const val EXTRA_PREFER_LIBREPODS = "extra_prefer_librepods"

        const val TARGET_JOIN_URL = "join_url"
        const val TARGET_CALENDAR = "calendar"
        const val TARGET_WEATHER = "weather"
        const val TARGET_HEALTH = "health"
        const val TARGET_WATCH = "watch"
        const val TARGET_AUDIO = "audio"
        const val TARGET_YT_MUSIC = "yt_music"
        const val TARGET_APP = "app"
    }
}
