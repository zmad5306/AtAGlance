package com.ataglance.widget.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast

/**
 * Sends a triaged brain-dump note directly to Google Keep when installed,
 * falling back cleanly to the Android share sheet if Keep is unavailable.
 */
object KeepShareHelper {

    private const val GOOGLE_KEEP_PACKAGE = "com.google.android.keep"

    fun sendToKeep(context: Context, text: String, subject: String = "Brain Dump"): Boolean {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return false

        val directIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            setPackage(GOOGLE_KEEP_PACKAGE)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, cleanText)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        if (tryStart(context, directIntent)) {
            return true
        }

        val fallbackShare = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, cleanText)
        }
        val chooser = Intent.createChooser(fallbackShare, "Save note to...").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (tryStart(context, chooser)) {
            true
        } else {
            Toast.makeText(context, "No notes app available to share with", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun tryStart(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
