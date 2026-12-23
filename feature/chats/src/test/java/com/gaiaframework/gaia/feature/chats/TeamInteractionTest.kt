package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.TeamPresetChange
import com.gaiaframework.gaia.core.domain.chat.TeamPresetState
import com.gaiaframework.gaia.core.domain.chat.TeamPresets
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamAttempt
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamEvent
import com.gaiaframework.gaia.core.model.AgentTeamLimits
import com.gaiaframework.gaia.core.model.AgentTeamNote
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamTask
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.MediaPage
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.TeamChoice
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class TeamInteractionTest {
    private val role = AgentTeamRole("role1", "Reviewer", "assistant", "worker", 3)
    private val attempt = AgentTeamAttempt(1, "worker", "child", "completed")
    private val first = AgentTeamTask("A", role.key, "Verify", "Passed", emptyList(), 1, "review", attempts = listOf(attempt))
    private val second = first.copy(key = "B", dependsOn = listOf("A"), state = "waiting", attempts = emptyList())
    private val third = second.copy(key = "C", dependsOn = listOf("B"))
    private val limits = AgentTeamLimits(8, 4, 3, false, 0)
    private val board = AgentTeam("parent", "Investigation", 7, "active", listOf(role), listOf(first, second, third), 9, limits = limits)

    @Test
    fun dependenciesExcludeDescendantsAndRespectBoardWideLimit() {
        assertTrue(board.availablePrerequisites("A").isEmpty())
        assertEquals(listOf(first), board.availablePrerequisites("B"))
        assertEquals(listOf(first, second), board.availablePrerequisites("C"))
        assertEquals(2, board.dependencyLimit(null))
        assertEquals(3, board.dependencyLimit("B"))
        assertEquals(0, board.copy(limits = limits.copy(maxDependencies = 1)).dependencyLimit(null))
    }

    @Test
    fun freshFollowUpKeepsAssistantAndCannotSendWhenDisabled() {
        val edit = board.draft(null).copy(messages = true, dependencies = listOf("A", "B")).change(board, null)
        val fresh = checkNotNull(edit.freshRole)
        assertEquals(role.assistantId, fresh.assistantId)
        assertNull(fresh.subagentId)
        assertTrue(fresh.key.startsWith("manual_") && fresh.key.length <= 48)
        assertEquals(fresh.key, edit.task.role)
        assertFalse(edit.task.allowMessages)
        assertEquals(listOf("A", "B"), edit.task.dependsOn)
        assertEquals(
            second.key,
            board
                .draft(second)
                .change(board, second)
                .task.key,
        )
        assertFalse(board.copy(limits = limits.copy(maxTasks = 1)).draft(null).fresh)
    }

    @Test
    fun eventLinksAndApprovalsMatchTheSameChildAttempt() {
        val event = AgentTeamEvent(1, 1, "review", "lead", "now", "A", childRunId = "child", attempt = 1)
        assertEquals(attempt, board.attemptFor(event))
        assertNull(board.attemptFor(event.copy(childRunId = null)))
        assertNull(board.attemptFor(event.copy(attempt = 2)))
        assertNull(board.attemptFor(event.copy(taskKey = "B")))
        val worker = Subagent("worker", "parent", "parent", "chat", "open", 2, "new", currentRunStatus = "waiting_for_approval")
        val links = TeamLinks(listOf(worker), { emptyList() }, null, {})
        assertFalse(links.needsApproval(attempt))
        assertTrue(links.needsApproval(attempt.copy(childRunId = "new")))
    }

    @Test
    fun closedBoardsEndPendingRetrievalEvenWhenRecipientIsStaleOrMissing() {
        val note = AgentTeamNote("note", "B", "A", "Check", "now", recipientRunId = attempt.childRunId)
        val running = attempt.copy(status = "running")
        val closed = board.copy(status = "completed")
        assertEquals("Pending retrieval", note.deliveryLabel(board, running))
        assertEquals("Pending retrieval", note.deliveryLabel(board.copy(status = "sealed"), running))
        assertEquals("Retrieval unknown", note.deliveryLabel(board, null))
        assertEquals("Not retrieved", note.deliveryLabel(board, attempt))
        assertEquals("Not retrieved", note.deliveryLabel(closed, running))
        assertEquals("Not retrieved", note.deliveryLabel(closed, null))
        assertEquals("Retrieved", note.copy(deliveredAt = "later").deliveryLabel(closed, null))
    }

    @Test
    fun evidenceOnlyComesFromCanonicalChildResult() {
        val run = Run("child", "chat", RunStatus.COMPLETED, resultMessageId = "result")
        val item = RunContent("file", mediaId = "report", fileName = "test.txt")
        val result = ConversationMessage("result", 1, "assistant", null, listOf(item, item), "now", "chat", runId = "child")
        assertEquals(listOf(TeamEvidence("report", "test.txt")), listOf(result).evidenceFor(run))
        assertTrue(listOf(result.copy(runId = "different")).evidenceFor(run).isEmpty())
        assertTrue(listOf(result.copy(conversationId = "elsewhere")).evidenceFor(run).isEmpty())
        assertTrue(listOf(result.copy(role = "user")).evidenceFor(run).isEmpty())
    }

    @Test
    fun libraryOnlySharesReadyFilesWithDistinctIds() {
        val file = MediaItem("evidence", "sample.csv", "file", null, null, status = "ready")
        val page = MediaPage(listOf(file, file, file.copy(id = "pending", status = "processing"), file.copy(id = "")))
        assertEquals(listOf(TeamEvidence("evidence", "sample.csv")), page.evidence())
    }

    @Test
    fun staleOrDisabledTeamChoicesNeverBecomeAvailable() {
        val state = TeamPresetState(AgentTeamCatalog(true, limits = limits))
        assertTrue(state.permits(null))
        assertTrue(state.permits(TeamChoice()))
        assertFalse(state.permits(TeamChoice("gone")))
        assertFalse(TeamPresetState().permits(TeamChoice()))
        assertEquals(8, state.roleLimit)
    }

    @Test
    fun uncertainSaveKeepsKeyAndUsesReceiptWithoutRequiringAnotherCatalogRead() =
        runTest {
            val repository = mockk<AgentTeamRepository>()
            val keys = mutableListOf<String>()
            val draft = AgentTeamPreset("", "Test", listOf(role), 0)
            val saved = draft.copy(id = "saved", revision = 1)
            coEvery { repository.catalog() } returns AgentTeamCatalog(true)
            coEvery { repository.save(draft, capture(keys)) } throws IOException() andThen saved
            var state = TeamPresetState()
            val presets = TeamPresets(repository) { state = it }
            presets.request(this)
            runCurrent()
            presets.request(this, TeamPresetChange(draft))
            runCurrent()
            assertTrue(state.error != null && !state.saving)
            presets.request(this, TeamPresetChange(draft))
            runCurrent()
            assertEquals(2, keys.size)
            assertEquals(keys.first(), keys.last())
            assertEquals(saved, state.presets.single())
            assertEquals(TeamChoice(saved.id), state.receipt)
            coVerify(exactly = 1) { repository.catalog() }
        }
}
