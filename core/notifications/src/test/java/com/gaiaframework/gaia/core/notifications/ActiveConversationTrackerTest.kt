package com.gaiaframework.gaia.core.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveConversationTrackerTest {
    @Test
    fun `conversation is visible only while the app is foregrounded`() {
        val tracker = ActiveConversationTracker()
        tracker.setActive("conversation-1")

        assertFalse(tracker.isVisible("conversation-1"))

        tracker.setAppForeground(true)
        assertTrue(tracker.isVisible("conversation-1"))
        assertFalse(tracker.isVisible("conversation-2"))

        tracker.setAppForeground(false)
        assertFalse(tracker.isVisible("conversation-1"))
    }
}
