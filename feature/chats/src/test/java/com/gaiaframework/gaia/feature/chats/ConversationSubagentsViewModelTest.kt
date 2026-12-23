package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.model.AgentTeamSummary
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentPage
import com.gaiaframework.gaia.core.model.SubagentRunPage
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationSubagentsViewModelTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val authorization = kotlinx.coroutines.flow.MutableStateFlow<String?>("owner-a")
    private val workers =
        mockk<SubagentRepository>().apply {
            every { authorizationScope } returns authorization
            every { pendingOperation() } returns null
        }
    private val runs = mockk<RunRepository>()
    private val conversations = mockk<ConversationRepository>()

    init {
        coEvery { conversations.effectiveDelegationEnabled("conversation") } returns true
        coEvery { runs.run(any()) } coAnswers { runs.list("conversation").first { it.id == firstArg<String>() } }
    }

    private val parent = Run("parent", "conversation", RunStatus.RUNNING)
    private val childRun = Run("child-run", "child-conversation", RunStatus.RUNNING)
    private val child = Subagent("child", "parent", "parent", "child-conversation", "open", 1, "child-run", "child-run")

    @Test
    fun `overview excludes absent current and terminal work`() {
        val cases =
            listOf(
                child.copy(currentRunId = null, latestRunStatus = "queued") to true,
                child.copy(currentRunId = null, latestRunStatus = "running") to false,
                child.copy(currentRunStatus = "completed") to false,
                child.copy(currentRunStatus = "failed") to false,
                child.copy(currentRunStatus = "cancelled") to false,
                child.copy(state = "closed") to false,
                child.copy(state = "closing", currentRunId = null) to true,
            )
        cases.forEach { (worker, active) ->
            assertEquals(if (active) "Subagents - 1 active" else "Subagents", subagentRunLabel(listOf(worker)))
        }
    }

    @Test
    fun `failed unselected task retains its overview while selected approval stays recoverable`() =
        runTest(dispatcher.dispatcher) {
            val recovery = RunRecovery(childRun, 1, emptyList(), PendingRunApproval("approval", "Review action", null))
            configure(recovery)
            val other = parent.copy(id = "other")
            val prior = child.copy(id = "old-child", parentRunId = "other", rootRunId = "other")
            val summary = AgentTeamSummary("Background plan", 3, "active")
            coEvery { runs.subagentParents("conversation") } returns listOf(parent, other)
            val otherPage = SubagentPage(listOf(prior), team = summary)
            coEvery { workers.list("other", null) } returns otherPage
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            coEvery { workers.list("other", null) } throws IOException("Other parent offline")
            advanceTimeBy(3_000)
            runCurrent()
            assertEquals(
                "approval",
                model.state.value.currentApproval
                    ?.approvalRequestId,
            )
            assertEquals(
                listOf(prior),
                model.state.value.taskGroups
                    .single { it.parent.id == "other" }
                    .workers,
            )
            assertNotNull(
                model.state.value.taskGroups
                    .single { it.parent.id == "other" }
                    .error,
            )
            assertNotNull(model.state.value.error)
            val groups = model.state.value.taskGroups
            val retained = groups.single { it.parent.id == "other" }
            assertEquals(summary, retained.team)
            assertEquals(true, retained.teamMode)
            coEvery { workers.list("other", null) } returns otherPage
            advanceTimeBy(3_000)
            runCurrent()
            assertEquals(null, model.state.value.error)
            assertEquals(
                null,
                model.state.value.taskGroups
                    .single { it.parent.id == "other" }
                    .error,
            )
            model.stopObserving()
        }

    @Test
    fun `shared inspector retains multiple parent groups and approvals outside the selected task`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val history = parent.copy(id = "history", status = RunStatus.COMPLETED)
            val waiting = child.copy(currentRunStatus = "waiting_for_approval")
            val closed = child.copy(id = "old-child", parentRunId = "history", rootRunId = "history", state = "closed", currentRunId = null)
            coEvery { runs.subagentParents("conversation") } returns listOf(history, parent)
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(waiting))
            coEvery { workers.list("history", null) } returns SubagentPage(listOf(closed))
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", null, inspect = false)
            runCurrent()
            assertEquals(2, model.state.value.taskGroups.size)
            assertEquals(
                "Subagents · Needs approval",
                subagentRunLabel(
                    model.state.value.taskGroups
                        .first { it.parent.id == "parent" }
                        .workers,
                ),
            )
            model.selectParent("history")
            runCurrent()
            assertEquals(listOf(closed), model.state.value.workers)
            assertEquals(
                "Subagents · Needs approval",
                subagentRunLabel(
                    model.state.value.taskGroups
                        .first { it.parent.id == "parent" }
                        .workers,
                ),
            )
            model.draftChanged("Retained draft")
            model.selectParent("history")
            assertEquals("Retained draft", model.state.value.draft)
            authorization.value = "owner-b"
            runCurrent()
            assertEquals(emptyList<SubagentTaskGroup>(), model.state.value.taskGroups)
            model.stopObserving()
        }

    private fun configure(recovery: RunRecovery) {
        coEvery { runs.subagentParents(any()) } coAnswers { runs.list(firstArg()) }
        coEvery { runs.list("conversation") } returns listOf(parent)
        coEvery { workers.list("parent", null) } returns SubagentPage(listOf(child))
        coEvery { workers.get("child") } returns child
        coEvery { workers.runs("child", null) } returns SubagentRunPage(listOf(childRun))
        coEvery { runs.recovery("child-run") } returns recovery
        coEvery { conversations.messages("child-conversation", true) } returns emptyList()
    }
}
