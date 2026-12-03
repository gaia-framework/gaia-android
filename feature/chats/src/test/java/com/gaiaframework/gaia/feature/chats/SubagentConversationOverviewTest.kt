package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentRunPage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentConversationOverviewTest {
    private val origin = Run("origin", "conversation", RunStatus.COMPLETED, triggerMessageId = "question")
    private val later = origin.copy(id = "later", status = RunStatus.RUNNING)
    private val worker =
        Subagent("worker", "origin", "origin", "private", "open", 1, name = "Source reviewer", task = "Original task")
    private val oldRun = Run("old", "private", RunStatus.COMPLETED, resultMessageId = "old-result", parentRunId = "origin")

    @Test
    fun `conversation lists one stable worker and newest revision across repeated parent participation`() {
        val latest = worker.copy(revision = 3, task = "Current task", latestRunStatus = "completed")
        val other = worker.copy(id = "other")
        val state =
            SubagentsUiState(
                parentRunId = "origin",
                workers = listOf(worker),
                taskGroups = listOf(SubagentTaskGroup(origin, listOf(worker, other)), SubagentTaskGroup(later, listOf(latest))),
            )
        val entries = state.visibleWorkerEntries()
        assertEquals(listOf("worker", "other"), entries.map { it.worker.id })
        assertEquals(latest, entries.first().worker)
        assertEquals("later", entries.first().parentRunId)
        assertEquals("Completed", workerStatus(entries.first().worker))
    }

    @Test
    fun `canonical selected detail wins equal revisions and retains known legacy identity`() {
        val detail = worker.copy(task = "Updated from detail", latestRunStatus = "completed", name = null)
        val state =
            SubagentsUiState(
                parentRunId = "origin",
                workers = listOf(detail),
                taskGroups = listOf(SubagentTaskGroup(origin, listOf(worker))),
            )
        val canonical = state.conversationWorkerEntries().single().worker
        assertEquals("Source reviewer", canonical.name)
        assertEquals("Updated from detail", canonical.task)
    }

    @Test
    fun `message focus keeps the complete overview and exact response parent context`() {
        val newest = worker.copy(revision = 2, task = "New assignment")
        val state =
            SubagentsUiState(
                parentRunId = "origin",
                conversationOverview = true,
                focusedParentRunId = "origin",
                workers = listOf(worker),
                taskGroups =
                    listOf(
                        SubagentTaskGroup(origin, listOf(worker)),
                        SubagentTaskGroup(later, listOf(newest, worker.copy(id = "other"))),
                    ),
            )
        assertEquals(listOf("worker", "other"), state.visibleWorkerEntries().map { it.worker.id })
        assertEquals(
            "New assignment",
            state
                .visibleWorkerEntries()
                .first()
                .worker.task,
        )
        val selected = state.copy(selectedId = "worker").visibleWorkerEntries().single()
        assertEquals("origin", selected.parentRunId)
        assertEquals("New assignment", selected.worker.task)
    }

    @Test
    fun `assignment parent title and saved result use exact canonical identities`() {
        val question = message("question", "Inspect database authentication. Preserve details.", "conversation", "user")
        val oldResult = message("old-result", "Original result")
        val newerResult = message("new-result", "New result").copy(runId = "new")
        assertEquals("Inspect database authentication.", assignmentParentTitle(oldRun, listOf(origin), listOf(question)))
        assertEquals(oldResult, assignmentResult(oldRun, listOf(newerResult, oldResult)))
        assertNull(assignmentResult(oldRun.copy(resultMessageId = null), listOf(newerResult, oldResult)))
        assertEquals("Parent context unavailable", assignmentParentTitle(oldRun.copy(parentRunId = null), emptyList(), emptyList()))
    }

    @Test
    fun `blank canonical message identity never provides history and saved media remains present`() {
        val blank = message("", "Unrelated result")
        assertNull(assignmentResult(oldRun.copy(resultMessageId = ""), listOf(blank)))
        assertFalse(blank.belongsToAssignment(oldRun.copy(resultMessageId = "", triggerMessageId = "")))
        assertEquals(
            "Parent task origin",
            assignmentParentTitle(oldRun, listOf(origin.copy(triggerMessageId = "")), listOf(blank.copy(role = "user"))),
        )
        val media = message("old-result", "").copy(content = listOf(RunContent("image", mediaId = "saved-image")))
        assertEquals(
            "Saved result contains no text. View assignment to inspect its content.",
            assignmentResultPreview(oldRun, listOf(media)),
        )
    }

    @Test
    fun `history excludes foreign ambiguous and unattributed messages`() {
        assertTrue(message("old-result", "Result").belongsToAssignment(oldRun))
        assertTrue(message("question", "Exact instruction", role = "user").belongsToAssignment(oldRun.copy(triggerMessageId = "question")))
        assertFalse(message("unattributed", "Ambiguous").belongsToAssignment(oldRun))
        assertFalse(message("old-result", "Foreign", "foreign").belongsToAssignment(oldRun))
        assertFalse(message("old-result", "Contradictory identity").copy(runId = "new").belongsToAssignment(oldRun))
    }

    @Test
    fun `historical assignment cannot offer current approvals stop or followup while idle close stays worker scoped`() {
        val current = worker.copy(currentRunId = "current", currentRunStatus = "running")
        val state =
            SubagentsUiState(
                workers = listOf(current),
                selectedId = "worker",
                historySelection = true,
                selectedRunId = "old",
                activeParent = later,
                loading = false,
                draft = "Unsent follow-up",
                recovery = RunRecovery(oldRun, 1, emptyList(), PendingRunApproval("stale", "Old approval", null)),
            )
        assertTrue(state.reviewingHistoricalAssignment)
        assertNull(state.currentApproval)
        assertFalse(state.canSubmitInstruction)
        assertTrue(state.canActOnCurrentWorker)
        assertEquals("Working", workerStatus(current))
        assertEquals("Completed", assignmentStatus(oldRun))
        assertTrue(state.copy(historySelection = false).canSubmitInstruction)
    }

    @Test
    fun `changing overview parent preserves drafts but immediately clears verified action authority`() {
        val state =
            SubagentsUiState(
                parents = listOf(origin, later),
                parentRunId = "origin",
                conversationOverview = true,
                selectedId = "worker",
                activeParent = later,
                draft = "Unsent instruction",
                nameDraft = "Reviewer",
            ).selectingParent("later")
        assertEquals("Unsent instruction", state.draft)
        assertEquals("Reviewer", state.nameDraft)
        assertTrue(state.conversationOverview)
        assertNull(state.selectedId)
        assertNull(state.activeParent)
        assertTrue(state.loading)
    }

    @Test
    fun `unavailable selected assignment does not silently recover latest work or latest transcript`() =
        runTest {
            val workers = mockk<SubagentRepository>()
            val runs = mockk<RunRepository>()
            val conversations = mockk<ConversationRepository>()
            coEvery { workers.get("worker") } returns worker.copy(latestRunId = "current")
            coEvery { workers.runs("worker", null) } returns SubagentRunPage(listOf(oldRun.copy(id = "current")))
            val inspection = ChildRunInspector(workers, runs, conversations).inspect(worker, "missing")
            assertEquals("missing", inspection.runId)
            assertNull(inspection.recovery)
            assertTrue(inspection.messages.isEmpty())
            coVerify(exactly = 0) { runs.recovery(any()) }
            coVerify(exactly = 0) { conversations.messages(any(), any()) }
        }

    @Test
    fun `assignment history from a different private conversation fails closed`() =
        runTest {
            val workers = mockk<SubagentRepository>()
            val runs = mockk<RunRepository>()
            val conversations = mockk<ConversationRepository>()
            coEvery { workers.get("worker") } returns worker
            coEvery { workers.runs("worker", null) } returns SubagentRunPage(listOf(oldRun.copy(conversationId = "foreign")))
            val result = runCatching { ChildRunInspector(workers, runs, conversations).inspect(worker, "old") }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            coVerify(exactly = 0) { runs.recovery(any()) }
            coVerify(exactly = 0) { conversations.messages(any(), any()) }
        }

    @Test
    fun `message parent selects its exact assignment rather than latest and missing parent never recovers latest`() =
        runTest {
            val workers = mockk<SubagentRepository>()
            val runs = mockk<RunRepository>()
            val conversations = mockk<ConversationRepository>()
            coEvery { workers.get("worker") } returns worker.copy(latestRunId = "latest")
            coEvery { workers.runs("worker", null) } returns
                SubagentRunPage(listOf(oldRun.copy(id = "latest", parentRunId = "later"), oldRun))
            coEvery { runs.recovery("old") } returns RunRecovery(oldRun, 1, emptyList(), null)
            coEvery { conversations.messages("private", true) } returns emptyList()
            val inspector = ChildRunInspector(workers, runs, conversations)
            val focused = inspector.inspect(worker, null, preferredParentRunId = "origin")
            assertEquals("old", focused.runId)
            assertEquals(2, focused.runs.size)
            val unavailable = inspector.inspect(worker, null, preferredParentRunId = "missing")
            assertNull(unavailable.runId)
            assertNull(unavailable.recovery)
            coVerify(exactly = 0) { runs.recovery("latest") }
        }

    private fun message(
        id: String,
        text: String,
        conversation: String = "private",
        role: String = "assistant",
    ) = ConversationMessage(id, 1, role, null, listOf(RunContent("text", text)), null, conversation)
}
