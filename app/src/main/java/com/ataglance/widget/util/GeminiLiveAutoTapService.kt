package com.ataglance.widget.util

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates one-shot arming for [GeminiLiveAutoTapService].
 * The service stays completely idle unless armed by tapping AtAGlance's Gemini Live button.
 */
object GeminiLiveAutoTapController {
    private const val DEFAULT_ARM_WINDOW_MS = 6_000L
    private const val MIN_TAP_INTERVAL_MS = 350L

    private val armedUntilElapsedMs = AtomicLong(0L)
    private val lastTapAttemptElapsedMs = AtomicLong(0L)

    fun arm(durationMs: Long = DEFAULT_ARM_WINDOW_MS) {
        armedUntilElapsedMs.set(SystemClock.elapsedRealtime() + durationMs)
    }

    fun disarm() {
        armedUntilElapsedMs.set(0L)
    }

    fun isArmed(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val until = armedUntilElapsedMs.get()
        if (until == 0L) return false
        if (nowElapsedMs > until) {
            armedUntilElapsedMs.compareAndSet(until, 0L)
            return false
        }
        return true
    }

    internal fun shouldThrottleTap(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val prev = lastTapAttemptElapsedMs.get()
        if (nowElapsedMs - prev < MIN_TAP_INTERVAL_MS) return true
        return !lastTapAttemptElapsedMs.compareAndSet(prev, nowElapsedMs)
    }
}

internal data class NodeSignature(
    val contentDescription: String?,
    val text: String?,
    val viewIdResourceName: String?,
    val clickable: Boolean
)

/**
 * Pure, unit-testable matcher for identifying the "Gemini Live" start button while
 * avoiding false positives (active Live controls, chat body text, Search Live, etc.).
 */
internal object GeminiLiveNodeMatcher {

    private val exactStartLabels = setOf(
        "live",
        "gemini live",
        "switch to live",
        "go live",
        "go live with gemini",
        "talk live",
        "talk live with gemini",
        "start live",
        "start gemini live",
        "open live",
        "open gemini live",
        "live mode",
        "live conversation"
    )

    private val activeSessionLabels = setOf(
        "end live",
        "end live session",
        "close live",
        "stop live",
        "leave live",
        "pause live",
        "hold",
        "end call",
        "turn off video",
        "mute"
    )

    private val excludedKeywords = listOf(
        "end",
        "close",
        "stop",
        "exit",
        "leave",
        "pause",
        "mute",
        "settings",
        "learn",
        "more",
        "share",
        "history",
        "search",
        "promo",
        "banner",
        "feedback",
        "caption"
    )

    fun isActiveLiveSessionNode(node: NodeSignature): Boolean {
        val desc = node.contentDescription?.trim()?.lowercase().orEmpty()
        val txt = node.text?.trim()?.lowercase().orEmpty()
        if (desc in activeSessionLabels || txt in activeSessionLabels) return true
        val id = node.viewIdResourceName?.lowercase().orEmpty()
        return id.contains("live") && (
            id.contains("end") ||
                id.contains("close") ||
                id.contains("stop") ||
                id.contains("hangup") ||
                id.contains("mute")
            )
    }

    /**
     * Returns match priority (> 0 means match; higher is stronger) or 0 for non-match.
     */
    fun scoreStartLiveButton(node: NodeSignature): Int {
        val desc = node.contentDescription?.trim()?.lowercase().orEmpty()
        val txt = node.text?.trim()?.lowercase().orEmpty()
        val idFull = node.viewIdResourceName?.lowercase().orEmpty()
        val idName = idFull.substringAfter(":id/", idFull)

        if (isActiveLiveSessionNode(node)) return 0

        // Priority 3: Exact known Gemini Live button content-description or text
        if (desc in exactStartLabels) return 300
        if (txt in exactStartLabels) return 260

        // Priority 2: Resource ID name (after ":id/") strongly indicates the Live entry button
        if (idName.isNotBlank() && idName.contains("live") && excludedKeywords.none { idName.contains(it) }) {
            if (idName.contains("robin") || idName.contains("bard") || idName.contains("gemini") || idName.contains("button") || idName.contains("btn")) {
                return 220
            }
        }

        // Priority 1: Short content-description mentioning "live" with no exclusion words
        if (desc.isNotBlank() && desc.length <= 32 && desc.contains("live") && excludedKeywords.none { desc.contains(it) }) {
            return 150
        }

        return 0
    }
}

/**
 * Opt-in, scoped AccessibilityService that performs a single click on Gemini's "Live" button
 * immediately after the user taps AtAGlance's ✦ quick action.
 *
 * Scoped exclusively to com.google.android.apps.bard and com.google.android.googlequicksearchbox,
 * and returns immediately whenever [GeminiLiveAutoTapController.isArmed] is false.
 */
class GeminiLiveAutoTapService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!GeminiLiveAutoTapController.isArmed()) return
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg !in TARGET_PACKAGES) return

        val roots = collectCandidateRoots()
        if (roots.isEmpty()) return

        try {
            if (roots.any { containsActiveLiveSession(it) }) {
                GeminiLiveAutoTapController.disarm()
                return
            }

            val bestMatch = findBestStartLiveTarget(roots) ?: return
            if (GeminiLiveAutoTapController.shouldThrottleTap()) return

            val clickableTarget = findClickableAncestor(bestMatch) ?: bestMatch
            val clicked = runCatching {
                clickableTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }.getOrDefault(false)

            if (clicked) {
                GeminiLiveAutoTapController.disarm()
            }
        } catch (_: IllegalStateException) {
            // View hierarchy refreshed mid-traversal; next window content event will retry while armed.
        }
    }

    override fun onInterrupt() {
        GeminiLiveAutoTapController.disarm()
    }

    private fun collectCandidateRoots(): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        rootInActiveWindow?.let { root ->
            if (root.packageName?.toString() in TARGET_PACKAGES) {
                result += root
            }
        }
        runCatching { windows }.getOrNull()?.forEach { window ->
            val root = window.root ?: return@forEach
            if (root.packageName?.toString() in TARGET_PACKAGES && result.none { it == root }) {
                result += root
            }
        }
        return result
    }

    private fun containsActiveLiveSession(root: AccessibilityNodeInfo): Boolean {
        var found = false
        walkTree(root) { node ->
            if (GeminiLiveNodeMatcher.isActiveLiveSessionNode(node.toSignature())) {
                found = true
                false
            } else {
                true
            }
        }
        return found
    }

    private fun findBestStartLiveTarget(roots: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = 0
        for (root in roots) {
            walkTree(root) { node ->
                if (!node.isVisibleToUser || !node.isEnabled) return@walkTree true
                val score = GeminiLiveNodeMatcher.scoreStartLiveButton(node.toSignature())
                if (score > bestScore && (node.isClickable || findClickableAncestor(node) != null)) {
                    bestScore = score
                    bestNode = node
                }
                true
            }
        }
        return bestNode
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops < 5) {
            if (current.isClickable && current.isEnabled) return current
            current = current.parent
            hops++
        }
        return null
    }

    private fun walkTree(
        root: AccessibilityNodeInfo,
        maxNodes: Int = 250,
        visitor: (AccessibilityNodeInfo) -> Boolean
    ) {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < maxNodes) {
            val current = queue.removeFirst()
            visited++
            if (!visitor(current)) return
            val childCount = current.childCount
            for (i in 0 until childCount) {
                current.getChild(i)?.let { queue.add(it) }
            }
        }
    }

    private fun AccessibilityNodeInfo.toSignature(): NodeSignature = NodeSignature(
        contentDescription = contentDescription?.toString(),
        text = text?.toString(),
        viewIdResourceName = viewIdResourceName,
        clickable = isClickable
    )

    companion object {
        private val TARGET_PACKAGES = setOf(
            "com.google.android.apps.bard",
            "com.google.android.googlequicksearchbox"
        )

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            if (enabled.isBlank()) return false
            val component = ComponentName(context, GeminiLiveAutoTapService::class.java)
            val full = component.flattenToString()
            val short = component.flattenToShortString()
            return enabled.split(':').any { entry ->
                entry.equals(full, ignoreCase = true) || entry.equals(short, ignoreCase = true)
            }
        }
    }
}
