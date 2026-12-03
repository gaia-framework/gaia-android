package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.PendingRunApproval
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
class SubagentsViewModelTest {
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
    fun `active parent discovers its first worker after an initially empty page at three seconds`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            coEvery { workers.list("parent", null) } returns SubagentPage(emptyList())
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            assertEquals(emptyList<Subagent>(), model.state.value.workers)
            model.draftChanged("Retained instruction")
            model.setInspectorOpen(true)
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(child))
            advanceTimeBy(2_999)
            runCurrent()
            assertEquals(emptyList<Subagent>(), model.state.value.workers)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(listOf(child), model.state.value.workers)
            assertEquals("Retained instruction", model.state.value.draft)
            assertEquals(true, model.inspectorOpen.value)
            assertEquals(
                RunStatus.RUNNING,
                model.state.value.parents
                    .single()
                    .status,
            )
            model.stopObserving()
        }

    @Test
    fun `settled parent without active workers retains idle discovery cadence`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            coEvery { runs.list("conversation") } returns listOf(parent.copy(status = RunStatus.COMPLETED))
            coEvery { workers.list("parent", null) } returns SubagentPage(emptyList())
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            coVerify(exactly = 1) { workers.list("parent", null) }
            advanceTimeBy(14_999)
            runCurrent()
            coVerify(exactly = 1) { workers.list("parent", null) }
            advanceTimeBy(1)
            runCurrent()
            coVerify(exactly = 2) { workers.list("parent", null) }
            model.stopObserving()
        }

    @Test
    fun `closed queued detail assignment survives later overview and legacy detail omissions`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val original = "Exact original assignment. ".repeat(50)
            val queued = child.copy(state = "closed", currentRunId = null, latestRunId = null, task = original.take(240))
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(queued))
            coEvery { workers.get("child") } returns queued.copy(assignment = original)
            coEvery { workers.runs("child", null) } returns SubagentRunPage(emptyList())
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            assertEquals(
                original,
                model.state.value.workers
                    .single()
                    .assignment,
            )
            assertEquals(emptyList<Any>(), model.state.value.messages)
            coEvery { workers.get("child") } returns queued
            advanceTimeBy(15_001)
            runCurrent()
            assertEquals(
                original,
                model.state.value.workers
                    .single()
                    .assignment,
            )
            assertEquals(null, model.state.value.error)
            model.stopObserving()
        }

    @Test
    fun `replayed launcher preference preserves explicit parent selection and lost response retry key`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val older = parent.copy(id = "older")
            coEvery { runs.list("conversation") } returns listOf(parent, older)
            coEvery { workers.list(any(), null) } returns SubagentPage(emptyList())
            val keys = mutableListOf<String>()
            coEvery { workers.spawn("older", "Research", null, any(), "Researcher") } coAnswers {
                keys += arg<String>(3)
                throw IOException("Lost acknowledgement")
            }
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectParent("older")
            runCurrent()
            model.draftChanged(name = "Researcher")
            model.draftChanged("Research")
            model.submit()
            runCurrent()
            model.stopObserving()
            model.observe("conversation", "parent")
            runCurrent()
            assertEquals("older", model.state.value.parentRunId)
            assertEquals("Research", model.state.value.draft)
            model.submit()
            runCurrent()
            model.stopObserving()
            assertEquals(2, keys.size)
            assertEquals(keys[0], keys[1])
        }

    @Test
    fun `preference changes preserve lost admission keys for the same canonical parent and reset only for a different parent`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val other = parent.copy(id = "other")
            coEvery { runs.list("conversation") } returns listOf(parent, other)
            coEvery { workers.list(any(), null) } returns SubagentPage(emptyList())
            val keys = mutableListOf<Pair<String, String>>()
            coEvery { workers.spawn(any(), "Research", null, any(), "Researcher") } coAnswers {
                keys += arg<String>(0) to arg<String>(3)
                throw IOException("Lost acknowledgement")
            }
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", null)
            runCurrent()
            model.draftChanged(name = "Researcher")
            model.draftChanged("Research")
            model.submit()
            runCurrent()
            model.observe("conversation", "parent")
            runCurrent()
            assertEquals("Research", model.state.value.draft)
            model.submit()
            runCurrent()
            assertEquals(keys[0], keys[1])
            model.observe("conversation", "other")
            runCurrent()
            assertEquals("", model.state.value.draft)
            model.draftChanged(name = "Researcher")
            model.draftChanged("Research")
            model.submit()
            runCurrent()
            model.observe("conversation", null)
            runCurrent()
            assertEquals("Research", model.state.value.draft)
            model.submit()
            runCurrent()
            model.stopObserving()
            assertEquals(keys[2], keys[3])
            org.junit.Assert.assertNotEquals(keys[0].second, keys[2].second)
            assertEquals(listOf("parent", "parent", "other", "other"), keys.map { it.first })
        }

    @Test
    fun `acknowledged Close retains canonical closed identity and cannot submit against an open cached worker`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), PendingRunApproval("approval", "Review", null)))
            val closed = child.copy(state = "closed", revision = 2, currentRunId = null)
            coEvery { workers.close("child") } coAnswers {
                coEvery { runs.list("conversation") } throws IOException("Refresh offline")
                closed
            }
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            model.closeWorker()
            runCurrent()
            assertEquals(
                closed,
                model.state.value.workers
                    .single(),
            )
            assertNotNull(model.state.value.error)
            model.draftChanged("Must not send")
            model.submit()
            model.stopRun()
            model.decideApproval(true)
            model.closeWorker()
            runCurrent()
            model.stopObserving()
            coVerify(exactly = 1) { workers.close("child") }
            coVerify(exactly = 0) { workers.followUp(any(), any(), any()) }
            coVerify(exactly = 0) { runs.cancel(any()) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
        }

    @Test
    fun `acknowledged actions without a worker snapshot cannot reuse stale controls after failed refresh`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), PendingRunApproval("approval", "Review", null)))
            coEvery { runs.approve("child-run", "approval") } coAnswers {
                coEvery { runs.list("conversation") } throws IOException("Refresh offline")
                Unit
            }
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            model.decideApproval(true)
            runCurrent()
            assertEquals(true, model.state.value.actionRecoveryRequired)
            assertEquals(
                null,
                model.state.value.recovery
                    ?.pendingApproval,
            )
            model.draftChanged("Wait")
            model.submit()
            model.stopRun()
            model.closeWorker()
            model.decideApproval(true)
            runCurrent()
            model.stopObserving()
            coVerify(exactly = 1) { runs.approve("child-run", "approval") }
            coVerify(exactly = 0) { workers.followUp(any(), any(), any()) }
            coVerify(exactly = 0) { workers.close(any()) }
            coVerify(exactly = 0) { runs.cancel(any()) }
        }

    @Test
    fun `explicit parent outside the bounded list remains selected and discoverable`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val newer = parent.copy(id = "newer")
            coEvery { runs.list("conversation") } returns listOf(newer)
            coEvery { runs.run("parent") } returns parent
            coEvery { workers.list("newer", null) } returns SubagentPage(emptyList())
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.stopObserving()
            assertEquals("parent", model.state.value.parentRunId)
            assertEquals(
                listOf("parent", "newer"),
                model.state.value.parents
                    .map { it.id },
            )
            assertEquals(
                "child",
                model.state.value.workers
                    .single()
                    .id,
            )
            coVerify(exactly = 1) { workers.list("newer", null) }
        }

    @Test
    fun `missing explicit parent cannot replace selection with a different conversation`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            coEvery { runs.list("conversation") } returns listOf(parent.copy(id = "newer"))
            coEvery { runs.run("parent") } returns parent.copy(conversationId = "other")
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.stopObserving()
            assertEquals("parent", model.state.value.parentRunId)
            assertNotNull(model.state.value.error)
            assertEquals(emptyList<Subagent>(), model.state.value.workers)
            coVerify(exactly = 0) { workers.list(any(), any()) }
        }

    @Test
    fun `approvals and Stop target the actual child Run while Close targets the durable worker`() =
        runTest(dispatcher.dispatcher) {
            val recovery = RunRecovery(childRun, 1, emptyList(), PendingRunApproval("approval", "Review child action", null))
            configure(recovery)
            coEvery { runs.approve("child-run", "approval") } returns Unit
            coEvery { runs.cancel("child-run") } returns Unit
            coEvery { workers.close("child") } returns child.copy(state = "closing")
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            model.decideApproval(true)
            runCurrent()
            model.stopRun()
            runCurrent()
            model.closeWorker()
            runCurrent()
            model.stopObserving()
            coVerify(exactly = 1) { runs.approve("child-run", "approval") }
            coVerify(exactly = 1) { runs.cancel("child-run") }
            coVerify(exactly = 1) { workers.close("child") }
            coVerify(exactly = 0) { runs.approve("parent", any()) }
            coVerify(exactly = 0) { runs.cancel("parent") }
        }

    @Test
    fun `lost admission responses retain the same key on retry and reopen through durable parent Run discovery`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val keys = mutableListOf<String>()
            coEvery { workers.spawn("parent", "Research", null, any(), "Researcher") } coAnswers {
                keys += arg<String>(3)
                if (keys.size == 1) throw IOException("Lost response")
                child
            }
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", null)
            runCurrent()
            assertEquals("parent", model.state.value.parentRunId)
            model.draftChanged(name = "Researcher")
            model.draftChanged("Research")
            model.submit()
            runCurrent()
            assertNotNull(model.state.value.error)
            assertEquals("Research", model.state.value.draft)
            model.submit()
            runCurrent()
            model.stopObserving()
            assertEquals(2, keys.size)
            assertEquals(keys[0], keys[1])
            assertEquals("", model.state.value.draft)
            assertEquals("child-run", model.state.value.selectedRunId)
        }

    @Test
    fun `changed child approvals require recovery and do not approve a stale request`() =
        runTest(dispatcher.dispatcher) {
            val original = RunRecovery(childRun, 1, emptyList(), PendingRunApproval("old", "Old", null))
            configure(original)
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            coEvery { runs.recovery("child-run") } returns original.copy(pendingApproval = PendingRunApproval("new", "New", null))
            model.decideApproval(true)
            runCurrent()
            model.stopObserving()
            coVerify(exactly = 0) { runs.approve(any(), any()) }
            assertNotNull(model.state.value.error)
        }

    @Test
    fun `automatic inspection follows a parent admitted child turn while history selection stays explicit`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            val next = childRun.copy(id = "next")
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(child.copy(currentRunId = "next", latestRunId = "next")))
            coEvery { workers.get("child") } returns child.copy(currentRunId = "next", latestRunId = "next")
            coEvery { workers.runs("child", null) } returns SubagentRunPage(listOf(childRun, next))
            coEvery { runs.recovery("next") } returns RunRecovery(next, 1, emptyList(), PendingRunApproval("new", "New action", null))
            advanceTimeBy(3_000)
            runCurrent()
            assertEquals("next", model.state.value.selectedRunId)
            assertEquals(
                "new",
                model.state.value.recovery
                    ?.pendingApproval
                    ?.approvalRequestId,
            )
            model.selectRun("child-run")
            runCurrent()
            advanceTimeBy(3_000)
            runCurrent()
            assertEquals("child-run", model.state.value.selectedRunId)
            model.selectRun(null)
            runCurrent()
            assertEquals("next", model.state.value.selectedRunId)
            model.stopObserving()
        }

    @Test
    fun `closing inspection retains lightweight overview without downloading child history`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            model.setInspectorOpen(false)
            runCurrent()
            advanceTimeBy(3_000)
            runCurrent()
            coVerify(exactly = 1) { workers.runs("child", null) }
            coVerify(exactly = 1) { conversations.messages("child-conversation", true) }
            model.setInspectorOpen(true)
            runCurrent()
            coVerify(exactly = 2) { workers.runs("child", null) }
            model.stopObserving()
        }

    @Test
    fun `Stop requires returning from historical assignment to current work`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val queued = childRun.copy(id = "queued", status = RunStatus.QUEUED)
            coEvery { workers.runs("child", null) } returns SubagentRunPage(listOf(childRun, queued))
            coEvery { runs.recovery("queued") } returns RunRecovery(queued, 1, emptyList(), null)
            coEvery { runs.cancel("child-run") } returns Unit
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            model.selectRun("queued")
            runCurrent()
            model.stopRun()
            runCurrent()
            coVerify(exactly = 0) { runs.cancel(any()) }
            model.selectRun(null)
            runCurrent()
            model.stopRun()
            runCurrent()
            coVerify(exactly = 1) { runs.cancel("child-run") }
            coVerify(exactly = 0) { runs.cancel("queued") }
            model.stopObserving()
        }

    @Test
    fun `closing inspection during a follow-up does not leave overview polling busy`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val pending = CompletableDeferred<Run>()
            coEvery { workers.followUp("child", "Continue", any()) } coAnswers { pending.await() }
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            model.draftChanged("Continue")
            model.submit()
            runCurrent()
            model.setInspectorOpen(false)
            pending.complete(childRun.copy(id = "queued"))
            runCurrent()
            assertEquals(false, model.state.value.busy)
            assertEquals("", model.state.value.draft)
            model.stopObserving()
        }

    @Test
    fun `Stop refreshes a changed current turn without silently switching its cancellation target`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            val nextWorker = child.copy(currentRunId = "next", latestRunId = "next")
            val nextRun = childRun.copy(id = "next")
            coEvery { workers.get("child") } returns nextWorker
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(nextWorker))
            coEvery { workers.runs("child", null) } returns SubagentRunPage(listOf(nextRun))
            coEvery { runs.recovery("next") } returns RunRecovery(nextRun, 1, emptyList(), null)
            coEvery { runs.cancel("next") } returns Unit
            model.stopRun()
            runCurrent()
            coVerify(exactly = 0) { runs.cancel(any()) }
            assertEquals(
                "next",
                model.state.value.workers
                    .single()
                    .currentRunId,
            )
            assertEquals("The worker's current turn changed. Review the updated activity before stopping.", model.state.value.error)
            model.stopRun()
            runCurrent()
            coVerify(exactly = 1) { runs.cancel("next") }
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

    @Test
    fun `opening a newer parent Run in the same Conversation clears stale child inspection`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            model.stopObserving()
            val nextParent = parent.copy(id = "new-parent")
            coEvery { runs.list("conversation") } returns listOf(nextParent, parent)
            coEvery { workers.list("new-parent", null) } returns SubagentPage(emptyList())
            model.observe("conversation", "new-parent")
            runCurrent()
            model.stopObserving()
            assertEquals("new-parent", model.state.value.parentRunId)
            assertEquals(null, model.state.value.selectedId)
            assertEquals(null, model.state.value.recovery)
        }

    @Test
    fun `disabled delegation explains the policy failure and retains the unsent task`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            coEvery { workers.spawn("parent", "Research", null, any(), "Researcher") } throws
                GaiaServiceException(409, "delegation_disabled", "Disabled")
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.draftChanged(name = "Researcher")
            model.draftChanged("Research")
            model.submit()
            runCurrent()
            model.stopObserving()
            assertEquals("Research", model.state.value.draft)
            assertEquals("Delegation is disabled for this parent Run. Enable it before starting a new parent Run.", model.state.value.error)
        }
}
