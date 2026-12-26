package com.ataglance.widget.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * Multi-strategy launcher for Gemini Live on Pixel & Android devices.
 * Tries direct Gemini Live / voice entry points first, falling back gracefully
 * to the Gemini app or the system assistant if Google changes internal activity names.
 */
object GeminiLiveLauncher {

    private const val GEMINI_PACKAGE = "com.google.android.apps.bard"
    private const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"

    fun launch(context: Context) {
        val candidates = listOf(
            // 1. Direct Gemini Live exported entry point (when exposed by the installed Gemini version)
            Intent().apply {
                component = ComponentName(
                    GEMINI_PACKAGE,
                    "com.google.android.apps.bard.shellapp.BardEntryPointActivity"
                )
                putExtra("launch_live", true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 2. Standard launcher intent for Google Gemini app
            context.packageManager.getLaunchIntentForPackage(GEMINI_PACKAGE)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 3. System Voice Command (invokes Gemini when set as default digital assistant on Pixel)
            Intent(Intent.ACTION_VOICE_COMMAND).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 4. System Assist intent
            Intent(Intent.ACTION_ASSIST).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            // 5. Google App fallback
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
