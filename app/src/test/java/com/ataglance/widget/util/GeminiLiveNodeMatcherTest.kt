package com.ataglance.widget.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiLiveNodeMatcherTest {

    @Test
    fun matchesKnownGeminiLiveStartButtons() {
        val exact = NodeSignature(
            contentDescription = "Switch to Live",
            text = null,
            viewIdResourceName = null,
            clickable = true
        )
        val talkLive = NodeSignature(
            contentDescription = "Talk Live with Gemini",
            text = null,
            viewIdResourceName = null,
            clickable = true
        )
        val liveLabel = NodeSignature(
            contentDescription = "Live",
            text = null,
            viewIdResourceName = null,
            clickable = true
        )
        val resourceIdMatch = NodeSignature(
            contentDescription = "En direct",
            text = null,
            viewIdResourceName = "com.google.android.googlequicksearchbox:id/assistant_robin_live_button",
            clickable = true
        )

        assertTrue(GeminiLiveNodeMatcher.scoreStartLiveButton(exact) >= 260)
        assertTrue(GeminiLiveNodeMatcher.scoreStartLiveButton(talkLive) >= 260)
        assertTrue(GeminiLiveNodeMatcher.scoreStartLiveButton(liveLabel) >= 260)
        assertTrue(GeminiLiveNodeMatcher.scoreStartLiveButton(resourceIdMatch) >= 200)
    }

    @Test
    fun ignoresActiveSessionControlsAndNonLiveButtons() {
        val endLive = NodeSignature(
            contentDescription = "End Live",
            text = null,
            viewIdResourceName = "com.google.android.googlequicksearchbox:id/live_end_button",
            clickable = true
        )
        val mute = NodeSignature(
            contentDescription = "Mute",
            text = null,
            viewIdResourceName = null,
            clickable = true
        )
        val searchLive = NodeSignature(
            contentDescription = "Search Live",
            text = null,
            viewIdResourceName = null,
            clickable = true
        )
        val chatParagraph = NodeSignature(
            contentDescription = "Here is how live captions work in Android settings for accessibility users",
            text = null,
            viewIdResourceName = null,
            clickable = false
        )

        assertTrue(GeminiLiveNodeMatcher.isActiveLiveSessionNode(endLive))
        assertTrue(GeminiLiveNodeMatcher.isActiveLiveSessionNode(mute))
        assertEquals(0, GeminiLiveNodeMatcher.scoreStartLiveButton(endLive))
        assertEquals(0, GeminiLiveNodeMatcher.scoreStartLiveButton(searchLive))
        assertEquals(0, GeminiLiveNodeMatcher.scoreStartLiveButton(chatParagraph))
        assertFalse(GeminiLiveNodeMatcher.isActiveLiveSessionNode(searchLive))
    }
}
