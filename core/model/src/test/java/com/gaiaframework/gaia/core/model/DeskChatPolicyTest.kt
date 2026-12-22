package com.gaiaframework.gaia.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DeskChatPolicyTest {
    @Test
    fun freshAndUnknownChatsAndCallsExcludeRetainedDeskToolsWithoutRestoringDefaults() {
        val desk =
            listOf(
                "find_desk_items",
                "prepare_desk_item",
                "prepare_desk_mail",
                "prepare_desk_action",
                "list_mail_tracking",
                "track_mail_reply",
                "schedule_mail_briefing",
                "cancel_mail_tracking",
            )
        val other = listOf("web_search", "gmail_send")
        for (fresh in listOf(true, null)) {
            assertEquals(emptyList<String>(), desk.allowedChatTools(fresh))
            assertEquals(emptyList<String>(), desk.voiceTools(fresh))
            assertEquals(other, (desk + other).allowedChatTools(fresh))
            assertEquals(other, (desk + other).voiceTools(fresh))
        }
        assertEquals(desk, desk.allowedChatTools(false))
        assertEquals(desk, desk.voiceTools(false))
    }
}
