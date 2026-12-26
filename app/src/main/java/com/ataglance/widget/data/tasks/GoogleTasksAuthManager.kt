package com.ataglance.widget.data.tasks

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.ataglance.widget.model.WidgetSettings
import com.ataglance.widget.util.AppSigningInfo
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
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
 * Formats actionable Play Services OAuth diagnostics so configuration mismatches
 * (missing Android OAuth client, mismatched APK SHA-1, disabled Tasks API, or missing Test user)
 * are surfaced clearly instead of being hidden behind a generic "Sign-in canceled." message.
 */
object GoogleTasksAuthDiagnostics {

    private const val RESULT_OK = -1
    private const val RESULT_CANCELED = 0

    private const val STATUS_SERVICE_VERSION_UPDATE_REQUIRED = 2
    private const val STATUS_NETWORK_ERROR = 7
    private const val STATUS_INTERNAL_ERROR = 8
    private const val STATUS_DEVELOPER_ERROR = 10
    private const val STATUS_ERROR = 13
    private const val STATUS_INTERRUPTED = 14
    private const val STATUS_TIMEOUT = 15
    private const val STATUS_CANCELED = 16
    private const val STATUS_API_NOT_CONNECTED = 17
    private const val STATUS_SIGN_IN_FAILED = 12500
    private const val STATUS_SIGN_IN_CANCELLED = 12501
    private const val STATUS_SIGN_IN_IN_PROGRESS = 12502
    private const val STATUS_DEVELOPER_CONSOLE_NOT_SET_UP = 28444

    fun statusCodeLabel(statusCode: Int): String = when (statusCode) {
        STATUS_SERVICE_VERSION_UPDATE_REQUIRED -> "SERVICE_VERSION_UPDATE_REQUIRED"
        STATUS_NETWORK_ERROR -> "NETWORK_ERROR"
        STATUS_INTERNAL_ERROR -> "INTERNAL_ERROR"
        STATUS_DEVELOPER_ERROR -> "DEVELOPER_ERROR"
        STATUS_ERROR -> "ERROR"
        STATUS_INTERRUPTED -> "INTERRUPTED"
        STATUS_TIMEOUT -> "TIMEOUT"
        STATUS_CANCELED -> "CANCELED"
        STATUS_API_NOT_CONNECTED -> "API_NOT_CONNECTED"
        STATUS_SIGN_IN_FAILED -> "SIGN_IN_FAILED"
        STATUS_SIGN_IN_CANCELLED -> "SIGN_IN_CANCELLED"
        STATUS_SIGN_IN_IN_PROGRESS -> "SIGN_IN_CURRENTLY_IN_PROGRESS"
        STATUS_DEVELOPER_CONSOLE_NOT_SET_UP -> "DEVELOPER_CONSOLE_NOT_SET_UP"
        else -> runCatching { CommonStatusCodes.getStatusCodeString(statusCode) }
            .getOrDefault("UNKNOWN_STATUS")
    }

    fun formatApiError(
        statusCode: Int,
        statusMessage: String?,
        packageName: String,
        sha1: String? = null
    ): String {
        val label = statusCodeLabel(statusCode)
        val detail = cleanStatusDetail(statusCode, label, statusMessage)
        val detailSuffix = if (detail != null) ": $detail" else ""
        val shaHint = sha1?.let { " ($it)" }.orEmpty()

        return when (statusCode) {
            STATUS_NETWORK_ERROR ->
                "Google sign-in failed due to a network error (code $statusCode · $label)$detailSuffix. Check your connection and try again."

            STATUS_SERVICE_VERSION_UPDATE_REQUIRED,
            STATUS_API_NOT_CONNECTED ->
                "Google Play Services is unavailable or needs an update (code $statusCode · $label)$detailSuffix."

            STATUS_CANCELED,
            STATUS_SIGN_IN_CANCELLED ->
                "Google sign-in closed (code $statusCode · $label)$detailSuffix. " +
                    "If this happened right after picking an account, verify your Android OAuth 2.0 client in Google Cloud Console matches package $packageName and this APK's SHA-1$shaHint, that Google Tasks API is enabled, and that your account is listed under Audience → Test users."

            STATUS_DEVELOPER_ERROR,
            STATUS_DEVELOPER_CONSOLE_NOT_SET_UP,
            STATUS_SIGN_IN_FAILED,
            STATUS_INTERNAL_ERROR ->
                "Google Play Services rejected OAuth sign-in (code $statusCode · $label)$detailSuffix. " +
                    "Register package $packageName and this APK's SHA-1$shaHint as an Android OAuth 2.0 client in Google Cloud Console, enable Google Tasks API, and add your Google account under Audience → Test users."

            else ->
                "Google sign-in failed (code $statusCode · $label)$detailSuffix. " +
                    "Verify package $packageName, this APK's SHA-1$shaHint, Google Tasks API, and Test users in Google Cloud Console."
        }
    }

    fun formatNullIntentResult(
        resultCode: Int,
        packageName: String,
        sha1: String? = null
    ): String {
        val shaHint = sha1?.let { " ($it)" }.orEmpty()
        return if (resultCode == RESULT_CANCELED) {
            "Google Play Services closed sign-in (RESULT_CANCELED, no error data). " +
                "If you tapped your account and the sheet closed immediately, Play Services could not match package $packageName + this APK's SHA-1$shaHint to an Android OAuth 2.0 client in Google Cloud Console (or your account isn't listed under Audience → Test users, or Google Tasks API is disabled)."
        } else {
            "Google Play Services returned ${resultCodeLabel(resultCode)} with no authorization data. " +
                "Verify package $packageName and this APK's SHA-1$shaHint in Google Cloud Console."
        }
    }

    fun formatMissingTokenResult(
        resultCode: Int,
        packageName: String,
        sha1: String? = null
    ): String {
        val shaHint = sha1?.let { " ($it)" }.orEmpty()
        return if (resultCode == RESULT_CANCELED) {
            "Google Play Services closed sign-in (RESULT_CANCELED, no access token). " +
                "Verify your Android OAuth 2.0 client in Google Cloud Console matches package $packageName and this APK's SHA-1$shaHint, and that your account is added under Audience → Test users."
        } else {
            "Google Play Services finished (${resultCodeLabel(resultCode)}) without returning a Google Tasks access token. " +
                "Confirm the ${GoogleTasksAuthManager.TASKS_SCOPE} scope and Test user access for $packageName in Google Cloud Console."
        }
    }

    private fun resultCodeLabel(resultCode: Int): String = when (resultCode) {
        RESULT_OK -> "RESULT_OK (-1)"
        RESULT_CANCELED -> "RESULT_CANCELED (0)"
        else -> "resultCode=$resultCode"
    }

    private fun cleanStatusDetail(statusCode: Int, label: String, raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val withoutPrefix = trimmed
            .removePrefix("$statusCode:")
            .trim()
            .removePrefix(label)
            .trim()
            .removePrefix(":")
            .trim()
        return withoutPrefix.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }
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
                GoogleTasksAuthDiagnostics.formatApiError(
                    statusCode = e.statusCode,
                    statusMessage = e.status.statusMessage ?: e.message,
                    packageName = context.packageName,
                    sha1 = AppSigningInfo.getSha1Fingerprint(context)
                )
            )
        } catch (e: Exception) {
            GoogleTasksSignInAttempt.Failed(e.message ?: "Unable to connect to Google Play Services.")
        }
    }

    fun extractAccessTokenFromResult(intent: Intent?): Result<String> {
        val inferredCode = if (intent != null) Activity.RESULT_OK else Activity.RESULT_CANCELED
        return extractAccessTokenFromResult(inferredCode, intent)
    }

    fun extractAccessTokenFromResult(resultCode: Int, intent: Intent?): Result<String> {
        val sha1 = AppSigningInfo.getSha1Fingerprint(context)
        if (intent == null) {
            return Result.failure(
                IllegalStateException(
                    GoogleTasksAuthDiagnostics.formatNullIntentResult(
                        resultCode = resultCode,
                        packageName = context.packageName,
                        sha1 = sha1
                    )
                )
            )
        }
        return try {
            val result = authClient.getAuthorizationResultFromIntent(intent)
            val token = result.accessToken?.takeIf { it.isNotBlank() }
            if (resultCode == Activity.RESULT_OK && token != null) {
                Result.success(token)
            } else {
                Result.failure(
                    IllegalStateException(
                        GoogleTasksAuthDiagnostics.formatMissingTokenResult(
                            resultCode = resultCode,
                            packageName = context.packageName,
                            sha1 = sha1
                        )
                    )
                )
            }
        } catch (e: ApiException) {
            Result.failure(
                IllegalStateException(
                    GoogleTasksAuthDiagnostics.formatApiError(
                        statusCode = e.statusCode,
                        statusMessage = e.status.statusMessage ?: e.message,
                        packageName = context.packageName,
                        sha1 = sha1
                    ),
                    e
                )
            )
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "Google sign-in failed: ${e.message ?: e::class.java.simpleName}",
                    e
                )
            )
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
