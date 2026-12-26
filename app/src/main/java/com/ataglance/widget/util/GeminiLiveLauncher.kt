package com.ataglance.widget.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * Multi-strategy launcher for Gemini Live on Pixel & Android devices.
 * When the opt-in [GeminiLiveAutoTapService] accessibility helper is enabled, arms a
 * one-shot 6-second window so Gemini's "Live" button is tapped automatically right on open.
 */
object GeminiLiveLauncher {

    private const val GEMINI_PACKAGE = "com.google.android.apps.bard"
    private const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"

    fun launch(context: Context) {
        if (GeminiLiveAutoTapService.isEnabled(context)) {
            GeminiLiveAutoTapController.arm()
        }

        val candidates = listOf(
            // 1. Standalone Gemini shell entry point
            Intent().apply {
                component = ComponentName(
                    GEMINI_PACKAGE,
                    "com.google.android.apps.bard.shellapp.BardEntryPointActivity"
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 2. Standard launcher intent for Google Gemini app
            context.packageManager.getLaunchIntentForPackage(GEMINI_PACKAGE)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 3. Google App's Robin (Gemini) launcher entry point
            Intent().apply {
                component = ComponentName(
                    GOOGLE_APP_PACKAGE,
                    "com.google.android.apps.search.assistant.surfaces.voice.robin.launcher.RobinEntryPointActivity"
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 4. System Voice Command (invokes Gemini when set as default digital assistant on Pixel)
            Intent(Intent.ACTION_VOICE_COMMAND).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 5. System Assist intent
            Intent(Intent.ACTION_ASSIST).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 6. Google App fallback
            context.packageManager.getLaunchIntentForPackage(GOOGLE_APP_PACKAGE)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )

        for (intent in candidates) {
            if (intent == null) continue
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return
        }

        GeminiLiveAutoTapController.disarm()

        // Last resort: open Gemini web
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://gemini.google.com/")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }.onFailure {
            Toast.makeText(context, "Gemini app not found on this device", Toast.LENGTH_SHORT).show()
        }
    }
}
