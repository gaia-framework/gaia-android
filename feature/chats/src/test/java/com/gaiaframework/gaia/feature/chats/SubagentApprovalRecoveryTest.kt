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
import com.gaiaframework.gaia.core.model.SubagentPage
import com.gaiaframework.gaia.core.model.SubagentRunPage
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SubagentApprovalRecoveryTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val authorization = MutableStateFlow<String?>("owner")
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
    private val child =
        Subagent(
            "child",
            "parent",
            "parent",
            "child-conversation",
            "open",
            1,
            "child-run",
            "child-run",
            currentRunStatus = "running",
            currentRunStatusDetail = "waiting_for_approval",
        )
    private var recovery = RunRecovery(childRun, 1, emptyList(), PendingRunApproval("approval", "Review", null))
    private var messages = emptyList<ConversationMessage>()

    @Test
    fun `acknowledged approval stays hidden through stale successful refresh and reconnect`() =
        runTest(dispatcher.dispatcher) {
            val model = inspector()
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            try {
                assertNotNull(model.state.value.currentApproval)
                model.decideApproval(true)
                runCurrent()
                assertEquals(false, model.state.value.actionRecoveryRequired)
                assertEquals(null, model.state.value.currentApproval)
                assertEquals(
                    "Working",
                    workerStatus(
                        model.state.value.workers
                            .single(),
                    ),
                )
                assertEquals("Subagents - 1 active", subagentRunLabel(model.state.value.workers))
                assertEquals("child", model.state.value.selectedId)
                assertEquals("child-run", model.state.value.selectedRunId)
                model.stopObserving()
                model.observe("conversation", "parent")
                runCurrent()
                advanceTimeBy(3_000)
                runCurrent()
                assertEquals(null, model.state.value.currentApproval)
                model.decideApproval(false)
                runCurrent()
            } finally {
                model.stopObserving()
            }
            coVerify(exactly = 1) { runs.approve("child-run", "approval") }
            coVerify(exactly = 0) { runs.reject(any(), any()) }
        }

    @Test
    fun `fresh no-approval recovery clears waiting overview badges and an older Run cannot override current work`() =
        runTest(dispatcher.dispatcher) {
            recovery = recovery.copy(pendingApproval = null, statusDetail = null)
            val model = inspector()
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            try {
                assertEquals(
                    "Working",
                    workerStatus(
                        model.state.value.workers
                            .single(),
                    ),
                )
                assertEquals("Subagents - 1 active", subagentRunLabel(model.state.value.workers))
                model.setInspectorOpen(false)
                runCurrent()
                assertEquals(
                    "Working",
                    workerStatus(
                        model.state.value.workers
                            .single(),
                    ),
                )
                assertEquals("Needs approval", workerStatus(child.withRecoveredActivity(recovery.copy(run = childRun.copy(id = "older")))))
                assertEquals(
                    "Completed",
                    workerStatus(child.withRecoveredActivity(recovery.copy(run = childRun.copy(status = RunStatus.COMPLETED)))),
                )
            } finally {
                model.stopObserving()
            }
        }

    @Test
    fun `acknowledgement projects canonical Activity identities while preserving other Runs new requests and progressed tools`() =
        runTest(dispatcher.dispatcher) {
            prepareToolActivity()
            val model = inspector()
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            try {
                model.decideApproval(false)
                runCurrent()
                assertEquals(
                    listOf("rejected", "completed", "requires_approval"),
                    model.state.value.recovery!!
                        .partialContent
                        .map { it.status },
                )
                assertEquals(
                    listOf("rejected", "completed", "requires_approval"),
                    model.state.value.messages[0]
                        .content
                        .map { it.status },
                )
                assertEquals(
                    "requires_approval",
                    model.state.value.messages[1]
                        .content
                        .single()
                        .status,
                )
                recovery = recovery.copy(pendingApproval = PendingRunApproval("new-request", "New decision", null))
                advanceTimeBy(3_000)
                runCurrent()
                assertEquals(
                    "new-request",
                    model.state.value.currentApproval
                        ?.approvalRequestId,
                )
                assertEquals(
                    "Needs approval",
                    workerStatus(
                        model.state.value.workers
                            .single(),
                    ),
                )
                assertEquals(
                    "requires_approval",
                    model.state.value.recovery!!
                        .partialContent
                        .first()
                        .status,
                )
            } finally {
                model.stopObserving()
            }
        }

    @Test
    fun `acknowledged rejection only fences its exact Run and request while later approvals remain actionable`() =
        runTest(dispatcher.dispatcher) {
            val model = inspector()
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            try {
                model.decideApproval(false)
                runCurrent()
                assertEquals(null, model.state.value.currentApproval)
                model.decideApproval(false)
                runCurrent()
                recovery = recovery.copy(pendingApproval = PendingRunApproval("next", "New request", null))
                advanceTimeBy(3_000)
                runCurrent()
                assertEquals(
                    "next",
                    model.state.value.currentApproval
                        ?.approvalRequestId,
                )
                model.decideApproval(true)
                runCurrent()
                assertEquals(null, model.state.value.currentApproval)
                recovery = recovery.copy(run = childRun.copy(id = "next-run"))
                advanceTimeBy(3_000)
                runCurrent()
                assertEquals(
                    "next",
                    model.state.value.currentApproval
                        ?.approvalRequestId,
                )
                model.decideApproval(true)
                runCurrent()
            } finally {
                model.stopObserving()
            }
            coVerify(exactly = 1) { runs.reject("child-run", "approval") }
            coVerify(exactly = 1) { runs.approve("child-run", "next") }
            coVerify(exactly = 1) { runs.approve("next-run", "next") }
        }

    @Test
    fun `uncertain approval failure remains recoverable and is fenced only after acknowledgement`() =
        runTest(dispatcher.dispatcher) {
            val model = inspector()
            coEvery { runs.approve("child-run", "approval") } throws IOException("Lost response")
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            try {
                model.decideApproval(true)
                runCurrent()
                assertNotNull(model.state.value.error)
                advanceTimeBy(3_000)
                runCurrent()
                assertNotNull(model.state.value.currentApproval)
                coEvery { runs.approve("child-run", "approval") } returns Unit
                model.decideApproval(true)
                runCurrent()
                assertEquals(null, model.state.value.currentApproval)
            } finally {
                model.stopObserving()
            }
            coVerify(exactly = 2) { runs.approve("child-run", "approval") }
        }

    @Test
    fun `acknowledgement survives failed refresh and selected parent changes`() =
        runTest(dispatcher.dispatcher) {
            val model = inspector()
            val other = parent.copy(id = "other")
            coEvery { workers.list("other", null) } returns SubagentPage(emptyList())
            coEvery { runs.run("other") } returns other
            coEvery { runs.approve("child-run", "approval") } coAnswers {
                coEvery { runs.list("conversation") } throws IOException("Refresh offline")
            }
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            try {
                model.decideApproval(true)
                runCurrent()
                assertEquals(true, model.state.value.actionRecoveryRequired)
                assertEquals(null, model.state.value.currentApproval)
                coEvery { runs.list("conversation") } returns listOf(parent, other)
                model.selectParent("other")
                runCurrent()
                assertEquals(
                    "Working",
                    workerStatus(
                        model.state.value.taskGroups
                            .first { it.parent.id == "parent" }
                            .workers
                            .single(),
                    ),
                )
                model.selectParent("parent")
                runCurrent()
                model.selectWorker("child")
                runCurrent()
                assertEquals("parent", model.state.value.parentRunId)
                assertEquals("child", model.state.value.selectedId)
                assertEquals(null, model.state.value.currentApproval)
            } finally {
                model.stopObserving()
            }
        }

    @Test
    fun `failed acknowledged background activity does not block a different selected worker approval`() =
        runTest(dispatcher.dispatcher) {
            val model = inspector()
            val otherParent = parent.copy(id = "other-parent")
            val otherRun = childRun.copy(id = "other-run", conversationId = "other-child-conversation")
            val otherWorker =
                child.copy(
                    id = "other-worker",
                    parentRunId = otherParent.id,
                    conversationId = otherRun.conversationId,
                    currentRunId = otherRun.id,
                    latestRunId = otherRun.id,
                )
            coEvery { runs.subagentParents("conversation") } returns listOf(parent, otherParent)
            coEvery { workers.list(otherParent.id, null) } returns SubagentPage(listOf(otherWorker))
            coEvery { workers.get(otherWorker.id) } returns otherWorker
            coEvery { workers.runs(otherWorker.id, null) } returns SubagentRunPage(listOf(otherRun))
            coEvery { runs.recovery(otherRun.id) } returns
                RunRecovery(otherRun, 1, emptyList(), PendingRunApproval("other", "Other decision", null))
            coEvery { conversations.messages(otherRun.conversationId, true) } returns emptyList()
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            try {
                model.decideApproval(true)
                runCurrent()
                coEvery { runs.recovery("child-run") } throws IOException("Background activity unavailable")
                model.selectParent(otherParent.id)
                runCurrent()
                model.selectWorker(otherWorker.id)
                runCurrent()
                assertEquals(
                    "other",
                    model.state.value.currentApproval
                        ?.approvalRequestId,
                )
                assertEquals(otherWorker.id, model.state.value.selectedId)
                assertNotNull(model.state.value.error)
                model.decideApproval(true)
                runCurrent()
                assertEquals(null, model.state.value.currentApproval)
                coVerify(exactly = 1) { runs.approve(otherRun.id, "other") }
            } finally {
                model.stopObserving()
            }
        }

    @Test
    fun `authorization changes clear acknowledged private approval identity`() =
        runTest(dispatcher.dispatcher) {
            val model = inspector()
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            try {
                model.decideApproval(true)
                runCurrent()
                assertEquals(null, model.state.value.currentApproval)
                authorization.value = null
                runCurrent()
                assertEquals(null, model.state.value.selectedId)
                authorization.value = "another-owner"
                runCurrent()
                model.observe("conversation", "parent")
                runCurrent()
                model.selectWorker("child")
                runCurrent()
                assertEquals(
                    "approval",
                    model.state.value.currentApproval
                        ?.approvalRequestId,
                )
            } finally {
                model.stopObserving()
            }
        }

    private fun prepareToolActivity() {
        val pending =
            RunContent(
                "tool_invocation",
                toolInvocationId = "canonical-invocation",
                contentItemId = "canonical-content",
                functionName = "calculator",
                status = "requires_approval",
            )
        val completed = pending.copy(toolInvocationId = "completed", status = "completed")
        val unrelated =
            pending.copy(
                toolInvocationId = "unrelated",
                contentItemId = "unrelated-content",
                pendingApproval = PendingRunApproval("unrelated-request", "Other", null),
            )
        recovery =
            recovery.copy(
                run = recovery.run.copy(resultMessageId = "current"),
                partialContent = listOf(pending, completed, unrelated),
                pendingApproval =
                    recovery.pendingApproval!!.copy(
                        payload = Json.parseToJsonElement("[{\"providerCallId\":\"different-provider-call\"}]"),
                    ),
            )
        messages =
            listOf(
                ConversationMessage(
                    "current",
                    1,
                    "assistant",
                    null,
                    listOf(pending, completed, unrelated),
                    null,
                    "child-conversation",
                ),
                ConversationMessage("old", 2, "assistant", null, listOf(pending), null, "child-conversation", runId = "old-run"),
            )
    }

    private fun inspector(): SubagentsViewModel {
        coEvery { runs.subagentParents("conversation") } returns listOf(parent)
        coEvery { runs.list("conversation") } returns listOf(parent)
        coEvery { workers.list("parent", null) } coAnswers { SubagentPage(listOf(currentWorker())) }
        coEvery { workers.get("child") } coAnswers { currentWorker() }
        coEvery { workers.runs("child", null) } coAnswers { SubagentRunPage(listOf(recovery.run)) }
        coEvery { runs.recovery(any()) } coAnswers { recovery }
        coEvery { conversations.messages("child-conversation", true) } coAnswers { messages }
        coEvery { runs.approve(any(), any()) } returns Unit
        coEvery { runs.reject(any(), any()) } returns Unit
        return SubagentsViewModel(workers, runs, conversations)
    }

    private fun currentWorker() = child.copy(currentRunId = recovery.run.id, latestRunId = recovery.run.id)
}
