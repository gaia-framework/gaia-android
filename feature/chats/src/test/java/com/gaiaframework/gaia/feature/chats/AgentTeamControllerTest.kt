package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamEvent
import com.gaiaframework.gaia.core.model.AgentTeamEvents
import com.gaiaframework.gaia.core.model.AgentTeamTaskSpec
import com.gaiaframework.gaia.core.model.GaiaServiceException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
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
class AgentTeamControllerTest {
    private val teams = mockk<AgentTeamRepository>()
    private val snapshot = AgentTeam("parent", "Test", 3, "active", emptyList(), emptyList(), 2)
    private val change = TeamChange.FollowUp(3, AgentTeamTaskSpec("B", "qa", "Verify", "Test passes", emptyList()))

    init {
        val first = AgentTeamEvent(1, 2, "created", "lead", "now")
        val second = first.copy(sequence = 2, revision = 3)
        coEvery { teams.board("parent") } returns snapshot
        coEvery { teams.events("parent", 0) } returns AgentTeamEvents(listOf(first), 1)
        coEvery { teams.events("parent", 1) } returns AgentTeamEvents(listOf(second, first))
    }

    @Test
    fun lostResponseCanOnlyBeRetriedInItsPlanWithTheOriginalKeyAndPayload() =
        runTest {
            val requests = mutableListOf<String>()
            coEvery { teams.submit("parent", change, capture(requests)) } throws IOException() andThen Unit
            coEvery { teams.board("later") } returns snapshot.copy(rootRunId = "later", sequence = 0)
            val controller = AgentTeamController(backgroundScope, teams)
            controller.observe("parent")
            runCurrent()
            assertEquals(
                listOf(1L, 2L),
                controller.state.value.events
                    .map { it.sequence },
            )
            controller.submit(change)
            runCurrent()
            assertTrue(controller.state.value.retry)
            controller.observe("later")
            runCurrent()
            assertFalse(controller.state.value.retry)
            assertTrue(controller.state.value.editable)
            assertTrue(
                controller.state.value.events
                    .isEmpty(),
            )
            controller.retry()
            runCurrent()
            assertEquals(1, requests.size)
            controller.observe("parent")
            runCurrent()
            assertTrue(controller.state.value.retry)
            controller.retry()
            runCurrent()
            assertEquals(2, requests.size)
            assertEquals(requests.first(), requests.last())
            assertEquals(
                "parent",
                controller.state.value.board
                    ?.rootRunId,
            )
            assertFalse(controller.state.value.retry)
            controller.clear()
            assertNull(controller.state.value.board)
        }

    @Test
    fun lostResourceLockIsExplainedAndNotRetried() =
        runTest {
            val controller = AgentTeamController(backgroundScope, teams)
            controller.observe("parent")
            runCurrent()
            coEvery { teams.submit("parent", change, any()) } throws GaiaServiceException(409, "team_resource_lost", "Lost")
            controller.submit(change)
            runCurrent()
            assertFalse(controller.state.value.retry)
            assertTrue(
                controller.state.value.notice
                    .orEmpty()
                    .contains("resource lock"),
            )
            controller.retry()
            runCurrent()
            coVerify(exactly = 1) { teams.submit(any(), any(), any()) }
        }

    @Test
    fun staleBoardCannotBeEditedAgainWhileTheSavedRevisionIsLoading() =
        runTest {
            val updated = CompletableDeferred<AgentTeam>()
            val controller = AgentTeamController(backgroundScope, teams)
            controller.observe("parent")
            runCurrent()
            coEvery { teams.submit("parent", change, any()) } returns Unit
            coEvery { teams.board("parent") } coAnswers { updated.await() }
            controller.submit(change)
            runCurrent()
            assertFalse(controller.state.value.editable)
            controller.submit(change)
            runCurrent()
            coVerify(exactly = 1) { teams.submit(any(), any(), any()) }
            updated.complete(snapshot.copy(revision = 4))
            runCurrent()
            assertTrue(controller.state.value.editable)
            val current = controller.state.value
            assertEquals(4L, current.board?.revision)
        }

    @Test
    fun startingAPlanDefersToConcurrentLeadCreationAndKeepsTheWinningBoard() =
        runTest {
            val draft = PlanDraft("Objective", "Researcher", "Inspect", "Evidence", messages = true)
            val command = draft.start(messaging = false)
            assertFalse(command.task.allowMessages)
            assertTrue(command.role.key.startsWith("manual_"))
            assertEquals(command.task.role, command.role.key)
            coEvery { teams.catalog() } returns AgentTeamCatalog(true)
            coEvery { teams.submit("parent", command, any()) } throws GaiaServiceException(409, "team_conflict", "Created")
            val controller = AgentTeamController(backgroundScope, teams)
            controller.observe("parent", planned = false)
            runCurrent()
            coVerify(exactly = 0) { teams.board(any()) }
            controller.submit(command)
            runCurrent()
            assertEquals(snapshot, controller.state.value.board)
            assertNull(controller.state.value.creating)
            controller.retry()
            runCurrent()
            coVerify(exactly = 1) { teams.submit(any(), any(), any()) }
        }

    @Test
    fun conflictReloadsTheBoardWithoutRepeatingTheCommand() =
        runTest {
            coEvery { teams.submit(any(), any(), any()) } throws GaiaServiceException(409, "team_revision_conflict", "Stale")
            val controller = AgentTeamController(backgroundScope, teams)
            controller.observe("parent")
            runCurrent()
            coEvery { teams.board("parent") } returns snapshot.copy(revision = 4)
            controller.submit(change)
            runCurrent()
            assertEquals(
                4L,
                controller.state.value.board
                    ?.revision,
            )
            assertFalse(controller.state.value.retry)
            controller.retry()
            runCurrent()
            coVerify(exactly = 1) { teams.submit("parent", change, any()) }
        }
}
