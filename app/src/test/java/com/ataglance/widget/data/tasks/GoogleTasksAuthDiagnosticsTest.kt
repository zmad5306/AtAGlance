package com.ataglance.widget.data.tasks

import com.ataglance.widget.util.AppSigningInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleTasksAuthDiagnosticsTest {

    @Test
    fun formatSha1ProducesUppercaseColonSeparatedDigest() {
        // Known SHA-1 of "abc" = A9993E364706816ABA3E25717850C26C9CD0D89D
        val sha1 = AppSigningInfo.formatSha1("abc".toByteArray(Charsets.UTF_8))
        assertEquals(
            "A9:99:3E:36:47:06:81:6A:BA:3E:25:71:78:50:C2:6C:9C:D0:D8:9D",
            sha1
        )
    }

    @Test
    fun formatNullIntentCanceledExplainsOAuthSha1Mismatch() {
        val message = GoogleTasksAuthDiagnostics.formatNullIntentResult(
            resultCode = 0, // Activity.RESULT_CANCELED
            packageName = "com.ataglance.widget",
            sha1 = "AA:BB:CC"
        )
        assertTrue(message.contains("RESULT_CANCELED"))
        assertTrue(message.contains("com.ataglance.widget"))
        assertTrue(message.contains("AA:BB:CC"))
        assertTrue(message.contains("Test users"))
    }

    @Test
    fun formatApiErrorIncludesStatusCodeLabelAndServerDetail() {
        val message = GoogleTasksAuthDiagnostics.formatApiError(
            statusCode = 10,
            statusMessage = "10: Developer console is not set up correctly.",
            packageName = "com.ataglance.widget",
            sha1 = "11:22:33"
        )
        assertTrue(message.contains("code 10"))
        assertTrue(message.contains("DEVELOPER_ERROR"))
        assertTrue(message.contains("Developer console is not set up correctly."))
        assertTrue(message.contains("com.ataglance.widget"))
        assertTrue(message.contains("11:22:33"))
    }

    @Test
    fun formatApiErrorHandlesCanceledCodeWithActionableHint() {
        val message = GoogleTasksAuthDiagnostics.formatApiError(
            statusCode = 16,
            statusMessage = "16: ",
            packageName = "com.ataglance.widget",
            sha1 = "DE:AD:BE:EF"
        )
        assertTrue(message.contains("code 16"))
        assertTrue(message.contains("CANCELED"))
        assertTrue(message.contains("DE:AD:BE:EF"))
    }

    @Test
    fun formatApiErrorHandlesNetworkErrorSeparately() {
        val message = GoogleTasksAuthDiagnostics.formatApiError(
            statusCode = 7,
            statusMessage = null,
            packageName = "com.ataglance.widget",
            sha1 = "DE:AD:BE:EF"
        )
        assertTrue(message.contains("NETWORK_ERROR"))
        assertTrue(message.contains("connection"))
    }
}
