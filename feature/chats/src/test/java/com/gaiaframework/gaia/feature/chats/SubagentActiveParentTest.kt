package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentPage
import com.gaiaframework.gaia.core.model.SubagentRunPage
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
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
class SubagentActiveParentTest {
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

    init {
        coEvery { workers.followUpForParent(any(), any(), any(), any()) } coAnswers {
            workers.followUp(firstArg(), secondArg(), thirdArg())
        }
    }

    @Test
    fun `switching worker and new-worker modes cannot send using previous modes verified parent`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val older = parent.copy(id = "older")
            val retained = child.copy(parentConversationId = "conversation")
            coEvery { runs.list("conversation") } returns listOf(parent, older)
            coEvery { workers.list(any(), null) } returns SubagentPage(listOf(retained))
            coEvery { workers.get("child") } returns retained
            coEvery { workers.followUpForParent("child", "Follow up", any(), "parent") } returns childRun
            coEvery { workers.spawn("older", "New worker", null, any(), "Researcher") } returns retained
            val model = SubagentsViewModel(workers, runs, conversations)
            try {
                model.observe("conversation", "older")
                runCurrent()
                assertEquals("older", model.state.value.activeDelegatedParentId)
                val currentVerification = CompletableDeferred<Run>()
                coEvery { runs.run("parent") } coAnswers { currentVerification.await() }
                model.selectWorker("child")
                model.draftChanged("Follow up")
                assertEquals(null, model.state.value.activeDelegatedParentId)
                assertEquals(false, model.state.value.canSendInstruction)
                runCurrent()
                model.submit()
                runCurrent()
                coVerify(exactly = 0) { workers.followUpForParent(any(), any(), any(), any()) }
                currentVerification.complete(parent)
                runCurrent()
                assertEquals("parent", model.state.value.activeDelegatedParentId)
                model.submit()
                runCurrent()
                coVerify(exactly = 1) { workers.followUpForParent("child", "Follow up", any(), "parent") }
                val selectedVerification = CompletableDeferred<Run>()
                coEvery { runs.run("older") } coAnswers { selectedVerification.await() }
                model.selectWorker(null)
                model.draftChanged(name = "Researcher")
                model.draftChanged("New worker")
                assertEquals(null, model.state.value.activeDelegatedParentId)
                assertEquals(false, model.state.value.canSendInstruction)
                runCurrent()
                model.submit()
                runCurrent()
                coVerify(exactly = 0) { workers.spawn(any(), any(), any(), any(), any()) }
                selectedVerification.complete(older)
                runCurrent()
                assertEquals("older", model.state.value.activeDelegatedParentId)
                model.submit()
                runCurrent()
                coVerify(exactly = 1) { workers.spawn("older", "New worker", null, any(), "Researcher") }
            } finally {
                model.stopObserving()
            }
        }

    @Test
    fun `historical retained worker targets fresh delegated root before any children and survives reselection`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun.copy(status = RunStatus.COMPLETED), 1, emptyList(), null))
            val settled = parent.copy(status = RunStatus.COMPLETED)
            val fresh = parent.copy(id = "fresh")
            val retained = child.copy(currentRunId = null, parentConversationId = "conversation", latestRunStatus = "completed")
            coEvery { runs.subagentParents("conversation") } returns listOf(settled)
            coEvery { runs.list("conversation") } returns listOf(fresh, settled)
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(retained))
            coEvery { workers.get("child") } returns retained
            coEvery { workers.followUpForParent("child", "New assignment", any(), "fresh") } returns childRun.copy(parentRunId = "fresh")
            val model = SubagentsViewModel(workers, runs, conversations)
            try {
                model.observe("conversation", "parent")
                runCurrent()
                repeat(2) {
                    model.selectWorker("child")
                    runCurrent()
                    assertEquals("parent", model.state.value.parentRunId)
                    assertEquals("fresh", model.state.value.activeDelegatedParentId)
                    assertEquals(true, model.state.value.canSubmitInstruction)
                    assertEquals(
                        listOf("parent"),
                        model.state.value.taskGroups
                            .map { it.parent.id },
                    )
                }
                model.draftChanged("New assignment")
                model.submit()
                runCurrent()
                coVerify(exactly = 1) { workers.followUpForParent("child", "New assignment", any(), "fresh") }
                coVerify(exactly = 0) { workers.list("fresh", any()) }
            } finally {
                model.stopObserving()
            }
        }

    @Test
    fun `disabled or unavailable canonical permission disables fresh parent while keeping history readable`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            coEvery { conversations.effectiveDelegationEnabled("conversation") } returns false
            val model = SubagentsViewModel(workers, runs, conversations)
            try {
                model.observe("conversation", "parent")
                runCurrent()
                model.selectWorker("child")
                runCurrent()
                assertEquals(null, model.state.value.activeDelegatedParentId)
                assertEquals(false, model.state.value.canSubmitInstruction)
                assertEquals("child", model.state.value.selectedId)
                coEvery { conversations.effectiveDelegationEnabled("conversation") } throws IOException("Permission unavailable")
                advanceTimeBy(3_000)
                runCurrent()
                assertEquals(null, model.state.value.activeDelegatedParentId)
                assertEquals(
                    "child",
                    model.state.value.workers
                        .single()
                        .id,
                )
            } finally {
                model.stopObserving()
            }
        }

    @Test
    fun `canonical terminal or foreign root cannot inherit stale active list permission`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val model = SubagentsViewModel(workers, runs, conversations)
            try {
                model.observe("conversation", "parent")
                runCurrent()
                assertEquals("parent", model.state.value.activeDelegatedParentId)
                coEvery { runs.run("parent") } returns parent.copy(status = RunStatus.COMPLETED)
                advanceTimeBy(3_000)
                runCurrent()
                assertEquals(null, model.state.value.activeDelegatedParentId)
                coEvery { runs.run("parent") } returns parent.copy(conversationId = "foreign")
                advanceTimeBy(3_000)
                runCurrent()
                assertEquals(null, model.state.value.activeDelegatedParentId)
                coEvery { runs.run("parent") } returns parent.copy(subagentId = "nested")
                advanceTimeBy(3_000)
                runCurrent()
                assertEquals(null, model.state.value.activeDelegatedParentId)
            } finally {
                model.stopObserving()
            }
        }

    @Test
    fun `acknowledged spawn keeps its worker but followup waits for canonical parent recovery`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            coEvery { workers.list("parent", null) } returns SubagentPage(emptyList())
            coEvery { workers.spawn("parent", "Research", null, any(), "Researcher") } coAnswers {
                coEvery { runs.list("conversation") } throws IOException("Refresh offline")
                child
            }
            coEvery { workers.followUp("child", "Continue", any()) } returns childRun
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.draftChanged(name = "Researcher")
            model.draftChanged("Research")
            model.submit()
            runCurrent()
            assertEquals("child", model.state.value.selectedId)
            assertEquals(
                child,
                model.state.value.workers
                    .single(),
            )
            assertNotNull(model.state.value.error)
            model.draftChanged("Continue")
            model.submit()
            runCurrent()
            coVerify(exactly = 0) { workers.followUp("child", "Continue", any()) }
            coEvery { runs.list("conversation") } returns listOf(parent)
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(child))
            model.selectWorker("child")
            runCurrent()
            model.submit()
            runCurrent()
            model.stopObserving()
            coVerify(exactly = 1) { workers.spawn("parent", "Research", null, any(), "Researcher") }
            coVerify(exactly = 1) { workers.followUp("child", "Continue", any()) }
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
