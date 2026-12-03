package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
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
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SubagentRecoveryLifecycleTest {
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
    fun `recreated inspector explicitly retries retained payload after draft changes and terminal parent recovery`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            var pending: com.gaiaframework.gaia.core.domain.chat.PendingSubagentOperation? = null
            every { workers.pendingOperation() } answers { pending }
            var attempts = 0
            coEvery { workers.followUp("child", "Original instruction", any()) } coAnswers {
                if (attempts++ == 0) {
                    pending =
                        com.gaiaframework.gaia.core.domain.chat.PendingSubagentOperation(
                            com.gaiaframework.gaia.core.domain.chat.SubagentOperationKind.FOLLOW_UP,
                            "child",
                            "Original instruction",
                            idempotencyKey = "original-key",
                        )
                    throw IOException("Lost committed response")
                }
                pending = null
                childRun
            }
            val original = SubagentsViewModel(workers, runs, conversations)
            original.observe("conversation", "parent")
            runCurrent()
            original.selectWorker("child")
            runCurrent()
            original.draftChanged("Original instruction")
            original.submit()
            runCurrent()
            assertEquals(
                "Original instruction",
                original.state.value.unconfirmedInstruction
                    ?.text,
            )
            original.clearPrivateState()
            coEvery { runs.list("conversation") } returns listOf(parent.copy(status = RunStatus.COMPLETED))
            val model = SubagentsViewModel(workers, runs, conversations)
            try {
                model.observe("conversation", "parent")
                runCurrent()
                model.draftChanged("Different unsent draft")
                assertEquals(
                    "Original instruction",
                    model.state.value.unconfirmedInstruction
                        ?.text,
                )
                model.retryUnconfirmedInstruction()
                runCurrent()
                coVerify(exactly = 2) { workers.followUp("child", "Original instruction", any()) }
                assertEquals("Different unsent draft", model.state.value.draft)
                assertEquals(null, model.state.value.unconfirmedInstruction)
            } finally {
                model.stopObserving()
            }
        }

    @Test
    fun `authorization changes clear private worker state and cancel late approval mutation`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), PendingRunApproval("approval", "Private action", null)))
            val model = SubagentsViewModel(workers, runs, conversations)
            try {
                model.observe("conversation", "parent")
                runCurrent()
                model.selectWorker("child")
                runCurrent()
                model.draftChanged("Private unsent instruction")
                model.setInspectorOpen(true)
                val late = CompletableDeferred<RunRecovery>()
                coEvery { runs.recovery("child-run") } coAnswers
                    { kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { late.await() } }
                model.decideApproval(true)
                runCurrent()
                authorization.value = null
                runCurrent()
                assertEquals("", model.state.value.draft)
                assertEquals(false, model.inspectorOpen.value)
                assertEquals(emptyList<Subagent>(), model.state.value.workers)
                late.complete(RunRecovery(childRun, 1, emptyList(), PendingRunApproval("approval", "Private action", null)))
                runCurrent()
                coVerify(exactly = 0) { runs.approve(any(), any()) }
                authorization.value = "owner-b"
                runCurrent()
                assertEquals(null, model.state.value.parentRunId)
                assertEquals(null, model.state.value.recovery)
            } finally {
                model.stopObserving()
            }
        }

    @Test
    fun `delegated history survives a full page of ordinary Runs and current ordinary parent remains available`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val old = parent.copy(id = "old-delegated", status = RunStatus.COMPLETED)
            coEvery { runs.subagentParents("conversation") } returns listOf(old)
            coEvery { runs.list("conversation") } returns List(100) { parent.copy(id = "ordinary-$it") }
            coEvery { workers.list("old-delegated", null) } returns SubagentPage(emptyList())
            val model = SubagentsViewModel(workers, runs, conversations)
            try {
                model.observe("conversation", "old-delegated")
                runCurrent()
                assertEquals("old-delegated", model.state.value.parentRunId)
                assertEquals(
                    setOf("ordinary-0", "old-delegated"),
                    model.state.value.parents
                        .map { it.id }
                        .toSet(),
                )
                coVerify(exactly = 0) { workers.list("ordinary-0", any()) }
            } finally {
                model.stopObserving()
            }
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
