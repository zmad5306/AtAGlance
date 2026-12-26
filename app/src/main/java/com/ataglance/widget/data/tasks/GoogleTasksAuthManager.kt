package com.ataglance.widget.data.tasks

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.ataglance.widget.model.WidgetSettings
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface GoogleTasksSignInAttempt {
    data class Authorized(val accessToken: String) : GoogleTasksSignInAttempt
    data class NeedsUserConsent(val pendingIntent: PendingIntent) : GoogleTasksSignInAttempt
    data class Failed(val message: String) : GoogleTasksSignInAttempt
}

/**
 * Handles native Android "Sign in with Google" OAuth authorization for Google Tasks
 * using Play Services AuthorizationClient so tokens refresh silently without manual expiry.
 */
class GoogleTasksAuthManager(private val context: Context) {

    private val authClient by lazy { Identity.getAuthorizationClient(context) }

    private fun buildRequest(): AuthorizationRequest =
        AuthorizationRequest.Builder()
            .setRequestedScopes(listOf(Scope(TASKS_SCOPE)))
            .build()

    suspend fun beginInteractiveSignIn(): GoogleTasksSignInAttempt {
        return try {
            val result = authClient.authorize(buildRequest()).awaitTask()
            val pending = result.pendingIntent
            val token = result.accessToken
            when {
                result.hasResolution() && pending != null ->
                    GoogleTasksSignInAttempt.NeedsUserConsent(pending)
                !token.isNullOrBlank() ->
                    GoogleTasksSignInAttempt.Authorized(token)
                else ->
                    GoogleTasksSignInAttempt.Failed("Google authorization did not return an access token.")
            }
        } catch (e: ApiException) {
            GoogleTasksSignInAttempt.Failed(
                "Google sign-in failed (code ${e.statusCode}). Verify your Android OAuth client ID and SHA-1 in Google Cloud Console."
            )
        } catch (e: Exception) {
            GoogleTasksSignInAttempt.Failed(e.message ?: "Unable to connect to Google Play Services.")
        }
    }

    fun extractAccessTokenFromResult(intent: Intent?): Result<String> {
        if (intent == null) {
            return Result.failure(IllegalStateException("Sign-in canceled."))
        }
        try {
            val result = authClient.getAuthorizationResultFromIntent(intent)
            val token = result.accessToken?.takeIf { it.isNotBlank() }
            if (token != null) {
                return Result.success(token)
            }
            return Result.failure(IllegalStateException("No Google Tasks access token returned."))
        } catch (e: ApiException) {
            val message = if (e.statusCode == STATUS_CANCELED) {
                "Sign-in canceled."
            } else {
                "Google sign-in failed (code ${e.statusCode})."
            }
            return Result.failure(IllegalStateException(message, e))
        } catch (e: Exception) {
            return Result.failure(e)
        }
    }

    /**
     * Silently requests a fresh OAuth access token from Google Play Services for background sync.
     * Returns null if interactive consent is required or Play Services is unavailable.
     */
    suspend fun requestSilentAccessToken(): String? {
        return runCatching {
            val result = authClient.authorize(buildRequest()).awaitTask()
            if (result.hasResolution()) null else result.accessToken?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /**
     * Resolves the best available OAuth Bearer token:
     * 1. Fresh auto-refreshed token via Google Play Services when signed in
     * 2. Optional manual Bearer token fallback for testing
     */
    suspend fun resolveAccessToken(settings: WidgetSettings): String? {
        if (settings.googleTasksSignedIn) {
            val silent = requestSilentAccessToken()
            if (!silent.isNullOrBlank()) return silent
        }
        return settings.googleTasksBearerToken.trim().takeIf { it.isNotBlank() }
    }

    companion object {
        const val TASKS_SCOPE = "https://www.googleapis.com/auth/tasks"
        private const val STATUS_CANCELED = 16
    }
}

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { exc ->
        if (cont.isActive) cont.resumeWithException(exc)
    }
    addOnCanceledListener {
        if (cont.isActive) cont.cancel()
    }
}
