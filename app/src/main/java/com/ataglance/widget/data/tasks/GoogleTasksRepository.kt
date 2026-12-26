package com.ataglance.widget.data.tasks

import android.content.Context
import com.ataglance.widget.model.TaskItem
import com.ataglance.widget.model.WidgetSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Syncs tasks with the official Google Tasks REST API v1 using native auto-refreshing
 * Google Play Services OAuth tokens (or an optional manual Bearer token override).
 * Gracefully preserves local tasks when running offline or before Google OAuth is connected.
 */
class GoogleTasksRepository(
    private val context: Context? = null,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private suspend fun resolveToken(settings: WidgetSettings, tokenOverride: String?): String? {
        if (!tokenOverride.isNullOrBlank()) return tokenOverride.trim()
        val ctx = context
        if (ctx != null) {
            return GoogleTasksAuthManager(ctx).resolveAccessToken(settings)
        }
        return settings.googleTasksBearerToken.trim().takeIf { it.isNotBlank() }
    }

    suspend fun fetchRemoteTasks(
        settings: WidgetSettings,
        tokenOverride: String? = null
    ): List<TaskItem>? = withContext(Dispatchers.IO) {
        val token = resolveToken(settings, tokenOverride) ?: return@withContext null

        val listId = settings.googleTasksListId.ifBlank { "@default" }
        val url = "https://tasks.googleapis.com/tasks/v1/lists/$listId/tasks?showCompleted=false&maxResults=100"

        return@withContext runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val root = JSONObject(resp.body?.string().orEmpty())
                val items = root.optJSONArray("items") ?: return@withContext emptyList()
                val parsed = mutableListOf<TaskItem>()
                for (i in 0 until items.length()) {
                    val obj = items.optJSONObject(i) ?: continue
                    val status = obj.optString("status")
                    if (status == "completed") continue
                    val id = obj.optString("id")
                    val title = obj.optString("title").trim()
                    if (id.isBlank() || title.isBlank()) continue
                    val dueIso = obj.optString("due").take(10)
                    val notes = obj.optString("notes").trim()
                    parsed += TaskItem(
                        id = id,
                        title = title,
                        dueDateIso = dueIso,
                        completed = false,
                        syncedWithGoogle = true,
                        isInboxDump = false,
                        notes = notes
                    )
                }
                parsed
            }
        }.getOrNull()
    }

    suspend fun createRemoteTask(
        settings: WidgetSettings,
        title: String,
        dueDateIso: String,
        notes: String = "",
        tokenOverride: String? = null
    ): TaskItem? = withContext(Dispatchers.IO) {
        val token = resolveToken(settings, tokenOverride) ?: return@withContext null

        val listId = settings.googleTasksListId.ifBlank { "@default" }
        val url = "https://tasks.googleapis.com/tasks/v1/lists/$listId/tasks"

        val payload = JSONObject().apply {
            put("title", title.trim())
            if (dueDateIso.isNotBlank()) {
                put("due", "${dueDateIso.take(10)}T00:00:00.000Z")
            }
            if (notes.isNotBlank()) {
                put("notes", notes.trim())
            }
        }

        return@withContext runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val created = JSONObject(resp.body?.string().orEmpty())
                TaskItem(
                    id = created.optString("id"),
                    title = created.optString("title", title.trim()),
                    dueDateIso = created.optString("due", dueDateIso).take(10),
                    completed = false,
                    syncedWithGoogle = true,
                    isInboxDump = false,
                    notes = created.optString("notes", notes.trim())
                )
            }
        }.getOrNull()
    }

    suspend fun markRemoteTaskCompleted(
        settings: WidgetSettings,
        taskId: String,
        completed: Boolean,
        tokenOverride: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val token = resolveToken(settings, tokenOverride) ?: return@withContext false
        if (taskId.startsWith("local_") || taskId.startsWith("demo_") || taskId.startsWith("inbox_")) {
            return@withContext false
        }

        val listId = settings.googleTasksListId.ifBlank { "@default" }
        val url = "https://tasks.googleapis.com/tasks/v1/lists/$listId/tasks/$taskId"
        val payload = JSONObject().apply {
            put("status", if (completed) "completed" else "needsAction")
        }

        return@withContext runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .patch(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun deleteRemoteTask(
        settings: WidgetSettings,
        taskId: String,
        tokenOverride: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val token = resolveToken(settings, tokenOverride) ?: return@withContext false
        if (taskId.startsWith("local_") || taskId.startsWith("demo_") || taskId.startsWith("inbox_")) {
            return@withContext false
        }

        val listId = settings.googleTasksListId.ifBlank { "@default" }
        val url = "https://tasks.googleapis.com/tasks/v1/lists/$listId/tasks/$taskId"

        return@withContext runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .delete()
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }
}
