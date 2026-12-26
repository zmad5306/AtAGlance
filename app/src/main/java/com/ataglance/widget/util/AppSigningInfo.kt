package com.ataglance.widget.util

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * Extracts the running APK's signing certificate SHA-1 fingerprint formatted as uppercase
 * colon-separated hex (e.g. `AA:BB:CC:...`) for Google Cloud Console Android OAuth setup.
 */
object AppSigningInfo {

    fun getSha1Fingerprint(context: Context): String? {
        return runCatching {
            val pm = context.packageManager
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }

            val signingInfo = packageInfo.signingInfo ?: return null
            val signatures = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
            val certBytes = signatures?.firstOrNull()?.toByteArray() ?: return null
            formatSha1(certBytes)
        }.getOrNull()
    }

    internal fun formatSha1(certificateBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(certificateBytes)
        return digest.joinToString(":") { byte -> "%02X".format(byte) }
    }
}
