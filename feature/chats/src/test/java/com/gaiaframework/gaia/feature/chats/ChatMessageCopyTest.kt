package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.RunContent
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatMessageCopyTest {
    @Test fun copiesEveryAnswerBlockWithoutReasoningOrToolPayloads() {
        val message =
            ConversationMessage(
                "message",
                null,
                "assistant",
                null,
                listOf(
                    RunContent("reasoning_text", "Private reasoning"),
                    RunContent("text", "**First paragraph**\nSecond line."),
                    RunContent("tool_invocation", "Tool payload"),
                    RunContent("text", ""),
                    RunContent("image", url = "https://example.invalid/image"),
                    RunContent("text", "Last paragraph."),
                ),
                null,
                null,
            )
        assertEquals("**First paragraph**\nSecond line.\n\nLast paragraph.", message.copyableText())
        assertEquals(message.copyableText(), message.copy(role = "user").copyableText())
        assertEquals("", message.copy(content = listOf(RunContent("reasoning_text", "Hidden"))).copyableText())
    }
}
