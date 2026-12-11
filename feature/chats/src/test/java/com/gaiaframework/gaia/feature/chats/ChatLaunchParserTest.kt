package com.gaiaframework.gaia.feature.chats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLaunchParserTest {
    @Test
    fun `notification route preserves run recovery and approval targets`() {
        val launch = ChatLaunchParser.parse("chat/conversation-1?runId=run-2&approvalRequestId=approval-3")

        assertEquals("conversation-1", launch.conversationId)
        assertEquals("run-2", launch.runId)
        assertEquals("approval-3", launch.approvalRequestId)
    }

    @Test
    fun `identity citation preserves both chat and source message`() {
        val launch = ChatLaunchParser.parse("chat/conversation-1?messageId=source%3A2")

        assertEquals("conversation-1", launch.conversationId)
        assertEquals("source:2", launch.messageId)
    }

    @Test
    fun `camera shortcut opens a new camera chat`() {
        val launch = ChatLaunchParser.parse("chat/camera")

        assertTrue(launch.newChat)
        assertTrue(launch.openCamera)
    }
}
