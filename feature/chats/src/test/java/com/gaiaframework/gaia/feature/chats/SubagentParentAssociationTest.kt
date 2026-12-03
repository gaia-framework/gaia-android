package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import org.junit.Assert.assertEquals
import org.junit.Test

class SubagentParentAssociationTest {
    @Test fun `historical response keeps its exact parent instead of current turn`() {
        val state =
            ChatsUiState(
                presentationRunId = "new",
                resultMessageId = "new-result",
                subagentParentByResult = mapOf("old-result" to "old"),
            )
        val message = ConversationMessage("old-result", 1, "assistant", null, emptyList(), null, "conversation")
        assertEquals("old", state.subagentParent(message))
        assertEquals("direct", state.subagentParent(message.copy(runId = "direct")))
        assertEquals("new", state.subagentParent(message.copy(id = "new-result")))
        assertEquals("new", state.subagentParent(message.copy(id = "run:new")))
        assertEquals(null, state.subagentParent(message.copy(id = "unrelated")))
        assertEquals(null, state.subagentParent(message.copy(role = "user")))
    }

    @Test fun `cancelled parents without results and accepted Live tasks retain a fallback without duplicating messages`() {
        val response =
            ConversationMessage(
                "result",
                1,
                "assistant",
                null,
                listOf(
                    com.gaiaframework.gaia.core.model
                        .RunContent("text", "Completed response"),
                ),
                null,
                "conversation",
                runId = "completed",
            )
        val state =
            ChatsUiState(
                messages = listOf(response),
                delegatedParentIds = setOf("completed", "cancelled", "failed"),
            )
        assertEquals(listOf("cancelled", "failed", "live"), state.unanchoredSubagentParents(setOf("live", "completed")))
        assertEquals(emptyList<String>(), ChatsUiState().unanchoredSubagentParents())
    }
}
