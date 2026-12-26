package com.ataglance.widget.data.bluetooth

import com.ataglance.widget.model.AirPodsBatteryStatus

/**
 * Parses live AirPods battery and noise-control info from LibrePods' persistent notification
 * (`me.kavishdevar.librepods`), handling labeled ("L: 92% · R: 90% · Case: 74%"),
 * positional ("92% 90% 74%"), and single-percentage formats.
 */
object LibrePodsNotificationParser {

    private val leftRegex = Regex(
        """(?i)\b(?:left|l)\s*[:\-]?\s*[^\d%]{0,4}(\d{1,3})\s*%"""
    )
    private val rightRegex = Regex(
        """(?i)\b(?:right|r)\s*[:\-]?\s*[^\d%]{0,4}(\d{1,3})\s*%"""
    )
    private val caseRegex = Regex(
        """(?i)\b(?:case|c)\s*[:\-]?\s*[^\d%]{0,4}(\d{1,3})\s*%"""
    )
    private val anyPercentRegex = Regex("""(\d{1,3})\s*%""")

    fun parse(
        title: String,
        text: String,
        bigText: String = "",
        subText: String = "",
        lines: List<String> = emptyList(),
        notificationKey: String = "",
        nowEpochMs: Long = System.currentTimeMillis()
    ): AirPodsBatteryStatus? {
        val combined = listOf(title, text, bigText, subText, lines.joinToString(" "))
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        if (combined.isBlank()) return null

        val lower = combined.lowercase()
        if (
            lower.contains("not connected") ||
            lower.contains("disconnected") ||
            lower.contains("waiting for") ||
            lower.contains("searching")
        ) {
            return null
        }

        var left = leftRegex.find(combined)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..100 }
        var right = rightRegex.find(combined)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..100 }
        var casePct = caseRegex.find(combined)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..100 }
        var combinedPct: Int? = null

        if (left == null && right == null && casePct == null) {
            val allPcts = anyPercentRegex.findAll(combined)
                .mapNotNull { it.groupValues[1].toIntOrNull()?.takeIf { v -> v in 0..100 } }
                .toList()
            when (allPcts.size) {
                0 -> return null
                1 -> combinedPct = allPcts[0]
                2 -> {
                    left = allPcts[0]
                    right = allPcts[1]
                }
                else -> {
                    left = allPcts[0]
                    right = allPcts[1]
                    casePct = allPcts[2]
                }
            }
        }

        val noiseControl = when {
            lower.contains("noise cancellation") || lower.contains("noise control: anc") || Regex("""\banc\b""").containsMatchIn(lower) -> "ANC"
            lower.contains("transparency") -> "Transparency"
            lower.contains("adaptive") -> "Adaptive"
            else -> null
        }

        val cleanTitle = title.trim()
        val deviceName = when {
            cleanTitle.isNotBlank() &&
                !cleanTitle.contains("%") &&
                !cleanTitle.equals("LibrePods", ignoreCase = true) -> cleanTitle
            lower.contains("airpods max") -> "AirPods Max"
            lower.contains("airpods pro") -> "AirPods Pro"
            else -> "AirPods"
        }

        return AirPodsBatteryStatus(
            deviceName = deviceName,
            leftPercent = left,
            rightPercent = right,
            casePercent = casePct,
            combinedPercent = combinedPct,
            noiseControlMode = noiseControl,
            updatedAtEpochMs = nowEpochMs,
            notificationKey = notificationKey
        )
    }
}
