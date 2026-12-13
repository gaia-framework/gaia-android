package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.MessageVoice
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RunStatusPresentationTest {
    private val started = "2026-10-21T10:00:00Z"
    private val ended = "2026-10-21T10:02:00Z"
    private val run = Run("run", "chat", RunStatus.RUNNING, createdAt = started)

    @Test fun finishedToolHistoryDoesNotOverrideTheActiveStatus() {
        val tool = RunContent("tool_invocation", status = "executing")
        val streaming = ChatsUiState(activeRunId = "run", runs = listOf(run), streamedContent = listOf(tool))
        assertTrue(streaming.usingTool())
        assertFalse(streaming.copy(runReconnecting = true).usingTool())
        val text = RunContent("text", text = "The result")
        for (status in listOf("completed", "failed", "rejected", "cancelled", "requires_approval")) {
            assertFalse(streaming.copy(streamedContent = listOf(tool.copy(status = status), text)).usingTool())
        }
        assertEquals(
            "Waiting for budget",
            streaming
                .withRunEventMetadata("run.waiting_for_budget", null)
                .runs
                .single()
                .statusLabel(),
        )
        assertEquals(
            "Waiting to resume",
            streaming
                .withRunEventMetadata("run.recovery_required", null)
                .runs
                .single()
                .statusLabel(),
        )
    }

    @Test fun `elapsed time includes queued and approval wait and freezes at authoritative completion`() {
        val now = Instant.parse(ended).toEpochMilli()
        assertEquals(120L, run.elapsedSeconds(now))
        val completed = run.copy(status = RunStatus.COMPLETED, completedAt = ended)
        assertEquals(120L, completed.elapsedSeconds(now + 100_000))
        assertEquals("2m 00s", formatRunDuration(completed.elapsedSeconds(now)))
        assertEquals("27s", formatRunDuration(27))
        assertEquals("1h 01m", formatRunDuration(3660))
        assertEquals(0L, run.elapsedSeconds(Instant.parse(started).toEpochMilli() - 1000))
    }

    @Test fun `companion replaces the status on the same row even before run history arrives`() {
        val state = ChatsUiState(selectedConversationId = "chat", messages = listOf(message("answer", RunContent("text", text = "Hi"))))
        val rows = state.timeline()
        val completed = run.copy(status = RunStatus.COMPLETED)
        assertEquals(mapOf("answer" to run), state.statusAnchors(rows, run).rows)
        val saved = state.copy(showRunStatusAndDuration = true, runs = listOf(completed))
        assertEquals(mapOf("answer" to completed), saved.statusAnchors(rows, run).rows)
        assertEquals(saved.statusAnchors(rows, run), saved.statusAnchors(rows, null))
        val hidden = saved.copy(showRunStatusAndDuration = false)
        assertEquals(mapOf("answer" to run), hidden.statusAnchors(rows, run).rows)
        assertTrue(hidden.statusAnchors(rows, null).rows.isEmpty())
        assertTrue(hidden.statusAnchors(rows, run.copy(conversationId = "other")).rows.isEmpty())
        assertEquals(listOf(run), hidden.statusAnchors(emptyList(), run).unanchored)
    }

    @Test fun `missing or invalid server timestamps never invent local duration`() {
        assertNull(run.copy(createdAt = null).elapsedSeconds(123))
        assertNull(run.copy(createdAt = "bad").elapsedSeconds(123))
        assertNull(run.copy(status = RunStatus.FAILED).elapsedSeconds(123))
        assertNull(run.copy(status = RunStatus.CANCELLED, completedAt = "bad").elapsedSeconds(123))
        assertEquals("Duration unavailable", formatRunDuration(null))
    }

    @Test fun `labels distinguish durable wait details and terminal outcomes`() {
        val labels =
            mapOf(
                "cancelling" to "Cancelling",
                "waiting_for_approval" to "Waiting for approval",
                "waiting_for_workspace" to "Preparing workspace",
                "waiting_for_voice_context" to "Waiting for your response",
                "waiting_for_recovery" to "Waiting to resume",
            )
        labels.forEach { (detail, label) -> assertEquals(label, run.copy(statusDetail = detail).statusLabel()) }
        val waiting = run.copy(status = RunStatus.WAITING_FOR_SUBAGENTS)
        assertTrue(waiting.isActive)
        assertEquals("Waiting for subagents", waiting.statusLabel())
        assertEquals("Waiting for budget", run.copy(statusDetail = "waiting_for_budget").statusLabel())
        assertEquals("Queued", run.copy(status = RunStatus.QUEUED).statusLabel())
        assertEquals("Running", run.statusLabel())
        assertEquals("Reconnecting", run.statusLabel(reconnecting = true))
        assertEquals("Waiting for approval", run.statusLabel(approval = true))
        for (status in listOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED)) {
            assertEquals(status.name.lowercase().replaceFirstChar(Char::titlecase), run.copy(status = status).statusLabel(approval = true))
        }
    }

    @Test fun `one row anchors first visible segment and keeps every original message`() {
        val messages =
            listOf(
                message("hidden", RunContent("reasoning_text", text = "hidden")),
                message("tool", RunContent("tool_invocation", toolInvocationId = "tool")),
                message("answer", RunContent("text", text = "Result")),
            )
        val state = ChatsUiState(messages = messages, showReasoning = false)
        val rows = state.timeline()
        val anchors = runStatusAnchors(rows, listOf(run), state)
        assertEquals(listOf("tool"), anchors.rows.keys.toList())
        assertTrue(anchors.unanchored.isEmpty())
        assertEquals(messages.map { it.id }, rows.map { it.message.id })
        val hiddenTools = state.copy(showToolInvocations = false)
        assertEquals(setOf("answer"), runStatusAnchors(rows, listOf(run), hiddenTools).rows.keys)
    }

    @Test fun `legacy result fallback and voice exclusion do not guess from neighboring text`() {
        val voice = message("voice", RunContent("text", text = "Spoken")).copy(voice = MessageVoice("session", "spoken"))
        val result = message("legacy", RunContent("text", text = "Result")).copy(runId = null)
        val unrelated = message("unrelated", RunContent("text", text = "Result")).copy(runId = null)
        val mixedVoiceSegment = message("voice-result", RunContent("text", text = "Voice task result"))
        val state = ChatsUiState(messages = listOf(voice, mixedVoiceSegment, result, unrelated))
        val anchors = runStatusAnchors(state.timeline(), listOf(run, run.copy(id = "legacy-run", resultMessageId = "legacy")), state)
        assertEquals(mapOf("legacy" to "legacy-run"), anchors.rows.mapValues { it.value.id })
        assertTrue(anchors.unanchored.isEmpty())
    }

    @Test fun `terminal event stops timing until terminal timestamp can be hydrated`() {
        val state = ChatsUiState(selectedConversationId = "chat", activeRunId = "run", runs = listOf(run))
        val terminal = state.withRunEventMetadata("run.completed", null).runs.single()
        assertEquals(RunStatus.COMPLETED, terminal.status)
        assertNull(terminal.elapsedSeconds(System.currentTimeMillis()))
        assertEquals(
            terminal,
            state
                .copy(runs = listOf(terminal))
                .withRunMetadata(run)
                .runs
                .single(),
        )
    }

    private fun message(
        id: String,
        content: RunContent,
    ) = ConversationMessage(id, null, "assistant", null, listOf(content), null, "chat", runId = "run")
}
