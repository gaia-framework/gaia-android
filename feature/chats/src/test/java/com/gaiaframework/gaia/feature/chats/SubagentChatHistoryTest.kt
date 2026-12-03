package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentProgressReport
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentChatHistoryTest {
    private val worker = Subagent("worker", "parent", "parent", "child", "open", 1)
    private val run =
        Run(
            "run",
            "child",
            RunStatus.COMPLETED,
            triggerMessageId = "request",
            resultMessageId = "answer",
            parentRunId = "parent",
            subagentId = "worker",
        )

    private fun row(
        id: String,
        role: String,
        runId: String? = null,
    ) = ConversationMessage(id, 1, role, null, listOf(RunContent("text", id)), null, "child", runId = runId)

    @Test fun `all activity keeps saved order while selected view only keeps owned messages`() {
        val messages =
            listOf(
                row("request", "user"),
                row("tool", "assistant", "run"),
                row("foreign", "assistant", "other"),
                row("answer", "assistant"),
            )
        val state = SubagentsUiState(selectedId = worker.id, workers = listOf(worker), runs = listOf(run), messages = messages)
        assertEquals(messages.map { it.id }, subagentChatMessages(state, null).map { it.id })
        assertEquals(listOf("request", "tool", "answer"), subagentChatMessages(state, "run").map { it.id })
        assertTrue(subagentChatMessages(state, "missing").isEmpty())
        assertTrue(subagentChatMessages(state.copy(runs = listOf(run.copy(conversationId = "foreign"))), "run").isEmpty())
        assertEquals("run", subagentChatRun(messages[1], messages, listOf(run))?.id)
        assertNull(subagentChatRun(messages[3], messages, listOf(run)))
    }

    @Test fun `progress follows the exact report tool before final output without hiding or mutating it`() {
        val report = SubagentProgressReport("report", "worker", "run", "parent", 1, "Progress", "2026-10-24T20:00:00Z")
        val tool =
            RunContent(
                "tool_invocation",
                functionName = "subagent_report",
                status = "completed",
                displayResult =
                    Json.parseToJsonElement(
                        """{"value":{"id":"report","subagentId":"worker","childRunId":"run","parentRunId":"parent"}}""",
                    ),
            )
        val message = row("answer", "assistant", "run").copy(content = listOf(tool, RunContent("text", "Answer")))
        val state =
            SubagentsUiState(
                selectedId = worker.id,
                workers = listOf(worker.copy(reports = listOf(report))),
                runs = listOf(run),
                messages = listOf(message),
            )
        val result = subagentChatMessages(state, null)
        assertEquals(listOf("tool_invocation", "text", "text"), result.single().content.map { it.type })
        assertEquals("Progress", result.single().content[1].text)
        assertEquals("Answer", result.single().content[2].text)
        assertEquals(2, message.content.size)
        assertEquals(result, subagentChatMessages(state.copy(messages = result), null))
        assertTrue(unlinkedChatReports(state, null).isEmpty())
        assertEquals(listOf(report), unlinkedChatReports(state.copy(messages = emptyList()), "run"))
        assertTrue(unlinkedChatReports(state.copy(messages = emptyList()), "missing").isEmpty())
        assertTrue(unlinkedChatReports(state.copy(runs = listOf(run.copy(parentRunId = "other"))), null).isEmpty())
        assertEquals(2, subagentChatMessages(state.copy(messages = listOf(message.copy(runId = "foreign"))), null).single().content.size)
    }

    @Test fun `status colors preserve terminal precedence and all active waiting categories`() {
        assertEquals("success", assignmentTone(run.copy(statusDetail = "waiting_for_approval")))
        assertEquals("Completed", assignmentStatus(run.copy(statusDetail = "waiting_for_approval")))
        assertEquals("danger", assignmentTone(run.copy(status = RunStatus.FAILED)))
        assertEquals("neutral", assignmentTone(run.copy(status = RunStatus.CANCELLED)))
        listOf("waiting_for_approval", "waiting_for_voice_context", "waiting_for_recovery", "cancelling").forEach {
            assertEquals("warning", assignmentTone(run.copy(status = RunStatus.RUNNING, statusDetail = it)))
        }
        assertEquals("info", assignmentTone(run.copy(status = RunStatus.RUNNING, statusDetail = "waiting_for_workspace")))
        assertEquals("warning", assignmentTone(run.copy(status = RunStatus.QUEUED, statusDetail = "waiting_for_approval")))
        assertEquals("Waiting for approval", assignmentStatus(run.copy(status = RunStatus.QUEUED, statusDetail = "waiting_for_approval")))
        assertEquals("neutral", assignmentTone(run.copy(status = RunStatus.RUNNING, statusDetail = "future_status")))
        assertEquals("Unknown", assignmentStatus(run.copy(status = RunStatus.RUNNING, statusDetail = "future_status")))
        assertEquals("neutral", assignmentTone(run.copy(status = RunStatus.QUEUED, statusDetail = "queued_backpressure")))
        assertEquals("6s", assignmentDuration(run.copy(createdAt = "2026-10-24T20:00:00Z", completedAt = "2026-10-24T20:00:06Z")))
        assertEquals("Result content unavailable.", assignmentCardOutcome(run, emptyList()))
        assertEquals("Result will appear when the work finishes.", assignmentCardOutcome(run.copy(status = RunStatus.RUNNING), emptyList()))
        assertEquals("Denied", assignmentCardOutcome(run.copy(status = RunStatus.FAILED, errorMessage = "Denied"), emptyList()))
        assertNull(assignmentDuration(run))
        assertNull(assignmentDuration(run.copy(createdAt = "2026-10-24T20:00:06Z", completedAt = "2026-10-24T20:00:00Z")))
    }
}
