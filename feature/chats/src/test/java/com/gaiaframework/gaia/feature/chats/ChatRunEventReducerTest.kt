package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.RunExecutionPause
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChatRunEventReducerTest {
    @Test fun `execution pauses retain content and cancellation without reporting a failure`() {
        val pauses = listOf("run.waiting_for_budget" to RunExecutionPause.BUDGET, "run.recovery_required" to RunExecutionPause.RECOVERY)
        pauses.forEach { (name, pause) ->
            val content = listOf(RunContent("text", "Saved progress"))
            val state =
                ChatRunEventReducer.reduce(
                    ChatsUiState(isSending = true, activeRunId = "run", streamedContent = content),
                    RunEvent(name, 9, null),
                )
            assertFalse(state.isSending)
            assertEquals("run", state.activeRunId)
            assertEquals(pause, state.executionPause)
            assertEquals(content, state.streamedContent)
            assertFalse(state.needsRunRecovery)
            assertNull(state.errorMessage)
            assertFalse(RunEvent(name, 9, null).isTerminal)
        }
    }

    @Test fun `saved pause stops progress but historical terminal detail cannot reopen a Run`() {
        val recovery =
            RunRecovery(
                Run("run", "one", RunStatus.RUNNING, errorMessage = "Execution limit reached"),
                10,
                emptyList(),
                null,
                "waiting_for_budget",
            )
        val state = ChatsUiState().withRecoveredRun(recovery)
        assertEquals(RunExecutionPause.BUDGET, state.executionPause)
        assertFalse(state.isSending)
        assertNull(state.errorMessage)
        assertEquals("run", state.activeRunId)
        assertNull(RunExecutionPause.from(RunStatus.FAILED, "waiting_for_budget"))
    }

    @Test
    fun `sequenced text deltas append to one content item`() {
        val first = ChatRunEventReducer.reduce(ChatsUiState(isSending = true), delta(4, "item-1", "Hello"))
        val second = ChatRunEventReducer.reduce(first, delta(5, "item-1", " world"))

        assertEquals(5L, second.lastSequence)
        assertEquals(1, second.streamedContent.size)
        assertEquals("Hello world", second.streamedContent.single().text)
    }

    @Test
    fun `approval event pauses the run with typed approval state`() {
        val state =
            ChatRunEventReducer.reduce(
                ChatsUiState(isSending = true, activeRunId = "run-1"),
                RunEvent(
                    name = "approval.required",
                    sequence = 8,
                    payload =
                        JsonObject(
                            mapOf(
                                "approvalRequestId" to JsonPrimitive("approval-1"),
                                "summary" to JsonPrimitive("Allow calendar access"),
                            ),
                        ),
                ),
            )

        assertFalse(state.isSending)
        assertNotNull(state.pendingApproval)
        assertEquals("approval-1", state.pendingApproval?.approvalRequestId)
    }

    @Test
    fun `terminal completion clears active run without persisting payload`() {
        val state =
            ChatRunEventReducer.reduce(
                ChatsUiState(isSending = true, activeRunId = "run-1"),
                RunEvent("run.completed", 12, JsonObject(mapOf("content" to JsonArray(emptyList())))),
            )

        assertFalse(state.isSending)
        assertNull(state.activeRunId)
        assertEquals(12L, state.lastSequence)
    }

    private fun delta(
        sequence: Long,
        itemId: String,
        text: String,
    ): RunEvent =
        RunEvent(
            name = "message.delta",
            sequence = sequence,
            payload =
                JsonObject(
                    mapOf(
                        "contentItemId" to JsonPrimitive(itemId),
                        "delta" to JsonPrimitive(text),
                    ),
                ),
        )
}
