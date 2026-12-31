package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeSessions
import com.gaiaframework.gaia.core.domain.chat.ChatDraftStore
import com.gaiaframework.gaia.core.domain.chat.ConversationHistory
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.MessagePage
import com.gaiaframework.gaia.core.domain.chat.PageRequest
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.notifications.ActiveConversationTracker
import com.gaiaframework.gaia.core.realtime.VoiceSessionController
import com.gaiaframework.gaia.core.realtime.VoiceSessionState
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // Related recovery cases share one deterministic repository and dispatcher fixture.
class ChatsViewModelTest {
    @Test
    fun newUnsentChatAndAssistantChangesRevokeCodePermissions() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            val api =
                CodeClient { _, _ ->
                    CodeReply(
                        200,
                        """{"enabled":true,"version":1,"chatTasks":true,"chatTaskPolicy":"automatic",
                        "chatDelegation":true,"canCreate":true}""",
                    )
                }
            val vm = viewModel(code = api)
            val code = requireNotNull(vm.code)
            vm.onAction(ChatsAction.NewChat)
            code.refresh(null, null)
            for (change in listOf(ChatsAction.NewChat, ChatsAction.Initialize("chat/new", 2L), ChatsAction.SelectAssistant("custom"))) {
                code.actions(true)
                code.suggestions(true)
                assertTrue("stop_code_task_automatic" in code.configure(vm.state.value).selectedToolFunctions)
                vm.onAction(change)
                assertFalse(code.state.value.managing)
                assertFalse(code.state.value.suggestions)
                vm.onAction(ChatsAction.SelectAssistant(null))
                assertTrue(code.configure(vm.state.value).selectedToolFunctions.isEmpty())
            }
        }

    @Test
    fun `mail prompt opens a new unsent chat without saving over another draft`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            coEvery { drafts.read() } returns ChatDraft(null, "Earlier work")
            val vm = viewModel()
            val desk = ChatsAction.Initialize("chat/new", 43L, deskPrompt = "Help me with my email. I’d like to ")
            vm.onAction(desk)
            advanceUntilIdle()
            assertEquals("Help me with my email. I’d like to ", vm.state.value.draft)
            assertEquals(false, vm.state.value.fresh)
            assertNull(vm.state.value.selectedConversationId)
            assertFalse(vm.state.value.showConversationList)
            vm.onAction(ChatsAction.FreshChanged(true))
            vm.onAction(desk)
            vm.onAction(desk.copy(deskPrompt = null))
            assertEquals(true, vm.state.value.fresh)
            assertEquals(desk.deskPrompt, vm.state.value.draft)
            vm.onAction(ChatsAction.NewChat)
            assertNull(vm.state.value.fresh)
            coVerify(exactly = 0) { runStarter.start(any()) }
            coVerify(exactly = 0) { drafts.write(any()) }
        }

    @Test fun `paused cancellation acknowledgement retains the Run until a terminal event confirms settlement`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            coEvery { drafts.write(any()) } returns Unit
            coEvery { runStarter.start(any()) } returns ChatRunStart(conversation("one"), emptyList(), "run")
            every { runs.events("run", null) } returns flowOf(RunEvent("run.waiting_for_budget", 1, null))
            val cancellationEvents = MutableSharedFlow<RunEvent>()
            every { runs.events("run", 2) } returns cancellationEvents
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { runs.requestCancellation("run") } returns Unit
            coEvery { runs.recovery("run") } returns
                RunRecovery(
                    Run("run", "one", RunStatus.RUNNING),
                    2,
                    emptyList(),
                    PendingRunApproval("still-pending", "Retained approval", null),
                    "cancelling",
                )
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("Task"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            vm.onAction(ChatsAction.CancelRun)
            runCurrent()
            assertEquals("run", vm.state.value.activeRunId)
            assertTrue(vm.state.value.runWriteBlocked)
            cancellationEvents.emit(RunEvent("run.cancelled", 3, null))
            advanceUntilIdle()
            assertEquals(null, vm.state.value.activeRunId)
            assertEquals(null, vm.state.value.executionPause)
        }

    @Test fun `budget event stops observing without recovering and original Run remains cancellable`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            coEvery { drafts.write(any()) } returns Unit
            coEvery { runStarter.start(any()) } returns ChatRunStart(conversation("one"), emptyList(), "run")
            every { runs.events("run", null) } returns
                flow {
                    emit(RunEvent("run.waiting_for_budget", 1, null))
                    error("The paused event stream must be closed")
                }
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { runs.requestCancellation("run") } returns Unit
            coEvery { runs.recovery("run") } returns RunRecovery(Run("run", "one", RunStatus.CANCELLED), 2, emptyList(), null)
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("Task"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            assertFalse(vm.state.value.isSending)
            assertEquals("run", vm.state.value.activeRunId)
            assertEquals(com.gaiaframework.gaia.core.model.RunExecutionPause.BUDGET, vm.state.value.executionPause)
            coVerify(exactly = 0) { runs.recovery(any()) }
            vm.onAction(ChatsAction.CancelRun)
            advanceUntilIdle()
            coVerify(exactly = 1) { runs.requestCancellation("run") }
            assertEquals(null, vm.state.value.activeRunId)
        }

    @Test fun `saved recovery pause does not open SSE or silently resume`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { conversations.messages(any()) } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { runs.recovery("linked") } returns
                RunRecovery(Run("linked", "one", RunStatus.RUNNING), 2, emptyList(), null, "waiting_for_recovery")
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.Initialize("chat/one?runId=linked"))
            advanceUntilIdle()
            assertFalse(vm.state.value.isSending)
            assertEquals("linked", vm.state.value.activeRunId)
            io.mockk.verify(exactly = 0) { runs.events(any(), any()) }
            coVerify(exactly = 0) { runs.resume(any()) }
        }

    @Test
    fun `stream timeout after accepted send recovers canonical pending approval without another write`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubStreamingSend()
            coEvery { runs.recovery("run") } returns approvalRecovery("approval-one")
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("one synthetic request"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            assertEquals(
                "approval-one",
                vm.state.value.pendingApproval
                    ?.approvalRequestId,
            )
            assertFalse(vm.state.value.approvalRecoveryRequired)
            assertTrue(vm.state.value.runWriteBlocked)
            coVerify(exactly = 1) { runStarter.start(any()) }
            coVerify(exactly = 1) { runs.recovery("run") }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
        }

    @Test
    fun `failed stream recovery blocks writes until an explicit status read succeeds`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubStreamingSend()
            coEvery { drafts.write(any()) } returns Unit
            coEvery { runs.recovery("run") } throws IOException("private response")
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("one synthetic request"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            assertTrue(vm.state.value.approvalRecoveryRequired)
            assertEquals(null, vm.state.value.pendingApproval)
            assertFalse(vm.state.value.isSending)
            assertFalse(
                vm.state.value.errorMessage
                    .orEmpty()
                    .contains("private"),
            )
            vm.onAction(ChatsAction.DraftChanged("do not send this"))
            vm.onAction(ChatsAction.Send())
            vm.onAction(decision(approved = true))
            advanceUntilIdle()
            coVerify(exactly = 1) { runStarter.start(any()) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
            coEvery { runs.recovery("run") } returns approvalRecovery("approval-one")
            vm.onAction(ChatsAction.RecoverApproval)
            advanceUntilIdle()
            assertEquals(
                "approval-one",
                vm.state.value.pendingApproval
                    ?.approvalRequestId,
            )
            assertFalse(vm.state.value.approvalRecoveryRequired)
            assertEquals(null, vm.state.value.errorMessage)
        }

    @Test
    fun `interrupted active stream reads status once without a reconnect loop`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubStreamingSend()
            coEvery { runs.recovery("run") } returns RunRecovery(Run("run", "one", RunStatus.RUNNING), 1, emptyList(), null)
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("one synthetic request"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            assertTrue(vm.state.value.approvalRecoveryRequired)
            assertTrue(vm.state.value.runWriteBlocked)
            coVerify(exactly = 1) { runs.recovery("run") }
            io.mockk.verify(exactly = 1) { runs.events("run", null) }
        }

    @Test
    fun `stream cancellation does not recover or resubmit an accepted request`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubStreamingSend()
            every { runs.events("run", null) } returns flow { throw CancellationException("screen cancelled") }
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("one synthetic request"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            coVerify(exactly = 0) { runs.recovery(any()) }
            coVerify(exactly = 1) { runStarter.start(any()) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
        }

    @Test
    fun `early clean stream closure and failed status read expose recovery without crashing`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubStreamingSend()
            every { runs.events("run", null) } returns emptyFlow()
            coEvery { runs.recovery("run") } throws IOException("offline")
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("one synthetic request"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            assertTrue(vm.state.value.approvalRecoveryRequired)
            assertTrue(vm.state.value.runWriteBlocked)
            assertFalse(vm.state.value.isSending)
            coVerify(exactly = 1) { runs.recovery("run") }
            coVerify(exactly = 1) { runStarter.start(any()) }
        }

    @Test
    fun `stream timeout after approval recovers terminal result without repeating the decision`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            val vm = viewModel()
            advanceUntilIdle()
            coEvery { runs.approve("run", "approval-one") } returns Unit
            every { runs.events("run", any()) } returns flow { throw IOException("stream timeout") }
            coEvery { runs.recovery("run") } returns completedRecovery()
            vm.onAction(decision(approved = true))
            advanceUntilIdle()
            assertFalse(vm.state.value.runWriteBlocked)
            assertEquals(null, vm.state.value.pendingApproval)
            coVerify(exactly = 1) { runs.approve("run", "approval-one") }
            coVerify(exactly = 0) { runStarter.start(any()) }
        }

    @Test fun `terminal metadata reconciles a disconnected cancelling run without another mutation`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubStreamingSend()
            val terminal = CompletableDeferred<Run>()
            coEvery { runs.conversationRuns("one") } returns emptyList()
            coEvery { runs.run("run") } coAnswers { terminal.await() }
            coEvery { runs.recovery("run") } returns RunRecovery(Run("run", "one", RunStatus.RUNNING), 1, emptyList(), null)
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))
            vm.onAction(ChatsAction.DraftChanged("Only send once"))
            vm.onAction(ChatsAction.Send())
            runCurrent()
            assertTrue(vm.state.value.needsRunRecovery)
            coEvery { runs.recovery("run") } returns
                RunRecovery(Run("run", "one", RunStatus.CANCELLED), 3, listOf(RunContent("text", "Partial result")), null)
            terminal.complete(Run("run", "one", RunStatus.CANCELLED))
            advanceUntilIdle()
            assertFalse(vm.state.value.runWriteBlocked)
            assertFalse(vm.state.value.needsRunRecovery)
            assertEquals(null, vm.state.value.activeRunId)
            assertEquals(null, vm.state.value.errorMessage)
            assertEquals(
                "Partial result",
                vm.state.value.streamedContent
                    .single()
                    .text,
            )
            coVerify(exactly = 2) { runs.recovery("run") }
            coVerify(exactly = 1) { runStarter.start(any()) }
            coVerify(exactly = 0) { runs.requestCancellation(any()) }
            coVerify(exactly = 0) { runs.resume(any()) }
        }

    @Test fun `failed terminal reconciliation remains explicit and never loops`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubStreamingSend()
            val terminal = CompletableDeferred<Run>()
            coEvery { runs.conversationRuns("one") } returns emptyList()
            coEvery { runs.run("run") } coAnswers { terminal.await() }
            coEvery { runs.recovery("run") } returns RunRecovery(Run("run", "one", RunStatus.RUNNING), 1, emptyList(), null)
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))
            vm.onAction(ChatsAction.DraftChanged("Only send once"))
            vm.onAction(ChatsAction.Send())
            runCurrent()
            coEvery { runs.recovery("run") } throws IOException("offline")
            terminal.complete(Run("run", "one", RunStatus.CANCELLED))
            advanceUntilIdle()
            assertTrue(vm.state.value.runWriteBlocked)
            assertTrue(vm.state.value.needsRunRecovery)
            coVerify(exactly = 2) { runs.recovery("run") }
            coEvery { runs.recovery("run") } returns completedRecovery()
            vm.onAction(ChatsAction.RecoverApproval)
            advanceUntilIdle()
            assertFalse(vm.state.value.runWriteBlocked)
            coVerify(exactly = 3) { runs.recovery("run") }
        }

    @Test fun `late nonterminal recovery cannot restore a run settled by terminal recovery`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubStreamingSend()
            val terminal = CompletableDeferred<Run>()
            val stale = CompletableDeferred<RunRecovery>()
            coEvery { runs.conversationRuns("one") } returns emptyList()
            coEvery { runs.run("run") } coAnswers { terminal.await() }
            coEvery { runs.recovery("run") } returns RunRecovery(Run("run", "one", RunStatus.RUNNING), 1, emptyList(), null)
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))
            vm.onAction(ChatsAction.DraftChanged("Only once"))
            vm.onAction(ChatsAction.Send())
            runCurrent()
            coEvery { runs.recovery("run") } coAnswers { stale.await() }
            vm.onAction(ChatsAction.RecoverApproval)
            runCurrent()
            coEvery { runs.recovery("run") } returns completedRecovery()
            terminal.complete(Run("run", "one", RunStatus.COMPLETED))
            runCurrent()
            assertNull(vm.state.value.activeRunId)
            stale.complete(RunRecovery(Run("run", "one", RunStatus.RUNNING), 1, emptyList(), null))
            advanceUntilIdle()
            assertNull(vm.state.value.activeRunId)
            assertFalse(vm.state.value.runWriteBlocked)
            coVerify(exactly = 3) { runs.recovery("run") }
            coVerify(exactly = 1) { runStarter.start(any()) }
            coVerify(exactly = 0) { runs.resume(any()) }
        }

    @Test fun `terminal metadata reconciles an externally cancelled execution pause without resuming`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubStreamingSend()
            val terminal = CompletableDeferred<Run>()
            coEvery { runs.conversationRuns("one") } returns emptyList()
            coEvery { runs.run("run") } coAnswers { terminal.await() }
            every { runs.events("run", null) } returns flowOf(RunEvent("run.waiting_for_budget", 1, null))
            coEvery { runs.recovery("run") } returns RunRecovery(Run("run", "one", RunStatus.CANCELLED), 2, emptyList(), null)
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.Initialize("chat/new"))
            advanceUntilIdle()
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))
            vm.onAction(ChatsAction.DraftChanged("Only once"))
            vm.onAction(ChatsAction.Send())
            runCurrent()
            assertFalse(vm.state.value.needsRunRecovery)
            assertTrue(vm.state.value.executionPause != null)
            terminal.complete(Run("run", "one", RunStatus.CANCELLED))
            advanceUntilIdle()
            assertNull(vm.state.value.activeRunId)
            assertNull(vm.state.value.executionPause)
            assertFalse(vm.state.value.runWriteBlocked)
            coVerify(exactly = 1) { runs.recovery("run") }
            coVerify(exactly = 0) { runs.resume(any()) }
            coVerify(exactly = 0) { runs.requestCancellation(any()) }
        }

    @Test fun `a paused run discovered after empty history keeps polling for terminal status`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubStreamingSend()
            val discovered = CompletableDeferred<String>()
            val terminal = CompletableDeferred<Run>()
            val running = Run("run", "one", RunStatus.RUNNING)
            coEvery { runs.conversationRuns("one") } returns emptyList()
            coEvery { runs.pendingRunId("one") } coAnswers { discovered.await() }
            coEvery { runs.run("run") } coAnswers { terminal.await() }
            coEvery { runs.recovery("run") } returns RunRecovery(running, 1, emptyList(), null, "waiting_for_recovery")

            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))
            vm.onAction(ChatsAction.SelectConversation("one"))
            runCurrent()
            coVerify(exactly = 1) { runs.conversationRuns("one") }
            discovered.complete("run")
            runCurrent()
            assertTrue(vm.state.value.executionPause != null)

            val cancelled = running.copy(status = RunStatus.CANCELLED)
            coEvery { runs.recovery("run") } returns RunRecovery(cancelled, 2, emptyList(), null)
            terminal.complete(cancelled)
            advanceUntilIdle()
            assertNull(vm.state.value.activeRunId)
            coVerify(exactly = 0) { runs.requestCancellation(any()) }
        }

    private fun stubStreamingSend() {
        stubFoundation(emptyList())
        coEvery { drafts.write(any()) } returns Unit
        coEvery { runStarter.start(any()) } returns ChatRunStart(conversation("one"), emptyList(), "run")
        coEvery { conversations.messages("one") } returns emptyList()
        coEvery { conversations.markRead(any(), any()) } returns Unit
        every { runs.events("run", null) } returns flow { throw IOException("stream timeout") }
    }

    @Test
    fun `successful send clears only the sent draft after its Run is accepted`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            coEvery { drafts.write(any()) } returns Unit
            val start = CompletableDeferred<ChatRunStart>()
            coEvery { runStarter.start(any()) } coAnswers { start.await() }
            every { runs.events("run", null) } returns flowOf(RunEvent("run.completed", 1, Json.parseToJsonElement("{}")))
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("send this"))
            val admitted = mutableListOf<Run>()
            vm.onAction(ChatsAction.Send { run, hasText -> if (hasText) admitted.add(run) })
            runCurrent()
            coVerify(exactly = 0) { drafts.clearIfMatches(any()) }
            assertTrue(admitted.isEmpty())
            val accepted = Run("run", "one", RunStatus.RUNNING)
            start.complete(ChatRunStart(conversation("one"), emptyList(), "run", run = accepted))
            advanceUntilIdle()
            assertEquals(listOf(accepted), admitted)
            coVerify(exactly = 1) { drafts.clearIfMatches(ChatDraft(null, "send this")) }

            assertEquals("", vm.state.value.draft)
            assertFalse(vm.state.value.runWriteBlocked)
        }

    @Test
    fun `failed linked recovery blocks another Run and exposes a read-only status retry`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { conversations.messages(any()) } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { drafts.write(any()) } returns Unit
            coEvery { runs.recovery("linked") } throws IllegalStateException("offline")
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.Initialize("chat/one?runId=linked"))
            advanceUntilIdle()

            assertEquals("linked", vm.state.value.activeRunId)
            assertTrue(vm.state.value.runWriteBlocked)
            assertTrue(vm.state.value.needsRunRecovery)
            vm.onAction(ChatsAction.DraftChanged("Do not send again"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            coVerify(exactly = 0) { runStarter.start(any()) }
            coEvery { runs.recovery("linked") } returns RunRecovery(Run("linked", "one", RunStatus.CANCELLED), 2, emptyList(), null)
            vm.onAction(ChatsAction.RecoverApproval)
            advanceUntilIdle()
            assertFalse(vm.state.value.runWriteBlocked)
            coVerify(exactly = 2) { runs.recovery("linked") }
        }

    @Test
    fun `failed starts and late starts after navigation do not erase recoverable text`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            coEvery { drafts.write(any()) } returns Unit
            coEvery { runStarter.start(any()) } throws IllegalStateException("offline")
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("keep this draft"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()

            assertEquals("keep this draft", vm.state.value.draft)
            coVerify(exactly = 0) { drafts.clearIfMatches(any()) }

            val start = CompletableDeferred<ChatRunStart>()
            coEvery { runStarter.start(any()) } coAnswers { start.await() }
            vm.onAction(ChatsAction.Send())
            runCurrent()
            vm.onAction(ChatsAction.Initialize("chat/new", requestGeneration = 9))
            vm.onAction(ChatsAction.DraftChanged("new draft"))
            start.complete(ChatRunStart(conversation("old"), emptyList(), "run"))
            advanceUntilIdle()

            assertEquals("new draft", vm.state.value.draft)
            coVerify(exactly = 0) { drafts.clearIfMatches(any()) }
        }

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val conversations = mockk<ConversationRepository>()
    private val runs = mockk<RunRepository>()
    private val drafts = mockk<ChatDraftStore>()
    private val assistants = mockk<AssistantRepository>()
    private val settings = mockk<SettingsRepository>()
    private val speech = mockk<SpeechRepository>()
    private val runStarter = mockk<ChatRunStarter>()
    private val userEvents = mockk<UserEventRepository>()
    private val voiceSessions = mockk<VoiceSessionController>()
    private val activeConversation = ActiveConversationTracker()

    @Test
    fun `duplicate approval taps execute only the scoped decision once`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            val acknowledgment = CompletableDeferred<Unit>()
            coEvery { runs.approve("run", "approval-one") } coAnswers { acknowledgment.await() }
            every { runs.events("run", 1) } returns flowOf(RunEvent("run.completed", 2, Json.parseToJsonElement("{}")))
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(decision(approved = true))
            vm.onAction(decision(approved = true))
            vm.onAction(decision(approved = false))
            runCurrent()

            assertTrue(vm.state.value.approvalSubmitting)
            coVerify(exactly = 1) { runs.approve("run", "approval-one") }
            coVerify(exactly = 0) { runs.reject(any(), any()) }
            acknowledgment.complete(Unit)
            advanceUntilIdle()
            assertEquals(null, vm.state.value.pendingApproval)
            assertFalse(vm.state.value.approvalSubmitting)
        }

    @Test
    fun `lost approval acknowledgment recovers completed media without another decision`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            val vm = viewModel()
            advanceUntilIdle()
            coEvery { runs.approve("run", "approval-one") } throws IllegalStateException("Connection lost")
            coEvery { runs.recovery("run") } returns completedRecovery()
            vm.onAction(decision(approved = true))
            advanceUntilIdle()
            val recoveredImage =
                vm.state.value.streamedContent
                    .single()
            assertEquals("saved-image", recoveredImage.mediaId)
            assertFalse(vm.state.value.approvalRecoveryRequired)
            coVerify(exactly = 1) { runs.approve(any(), any()) }
            coVerify(exactly = 0) { runStarter.start(any()) }
        }

    @Test
    fun `uncertain approval blocks writes until explicit read-only recovery succeeds`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            coEvery { drafts.write(any()) } returns Unit
            val vm = viewModel()
            advanceUntilIdle()
            coEvery { runs.approve("run", "approval-one") } throws IllegalStateException("Connection lost")
            coEvery { runs.recovery("run") } throws IllegalStateException("Offline")
            vm.onAction(decision(approved = true))
            advanceUntilIdle()

            assertTrue(vm.state.value.approvalRecoveryRequired)
            assertEquals(null, vm.state.value.pendingApproval)
            vm.onAction(decision(approved = true))
            vm.onAction(decision(approved = false))
            vm.onAction(ChatsAction.DraftChanged("Continue"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            coVerify(exactly = 1) { runs.approve(any(), any()) }
            coVerify(exactly = 0) { runs.reject(any(), any()) }
            coVerify(exactly = 0) { runStarter.start(any()) }

            val recovery = CompletableDeferred<RunRecovery>()
            coEvery { runs.recovery("run") } coAnswers { recovery.await() }
            vm.onAction(ChatsAction.RecoverApproval)
            vm.onAction(ChatsAction.RecoverApproval)
            runCurrent()
            coVerify(exactly = 3) { runs.recovery("run") }
            recovery.complete(completedRecovery())
            advanceUntilIdle()

            assertFalse(vm.state.value.approvalRecoveryRequired)
            assertFalse(vm.state.value.approvalSubmitting)
            assertEquals(null, vm.state.value.errorMessage)
        }

    @Test
    fun `late approval recovery failure cannot contaminate a new chat`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            val recovery = CompletableDeferred<RunRecovery>()
            val vm = viewModel()
            advanceUntilIdle()
            coEvery { runs.approve("run", "approval-one") } throws IllegalStateException("Lost acknowledgment")
            coEvery { runs.recovery("run") } coAnswers { recovery.await() }
            vm.onAction(decision(approved = true))
            runCurrent()
            vm.onAction(ChatsAction.NewChat)
            recovery.completeExceptionally(IllegalStateException("Offline"))
            advanceUntilIdle()

            assertEquals(null, vm.state.value.activeRunId)
            assertEquals(null, vm.state.value.pendingApproval)
            assertEquals(null, vm.state.value.errorMessage)
            assertFalse(vm.state.value.approvalRecoveryRequired)
            assertFalse(vm.state.value.isSending)
        }

    @Test
    fun `sequential approval uses the latest request identity and rejection does not resume execution`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            val vm = viewModel()
            advanceUntilIdle()
            coEvery { runs.approve("run", "approval-one") } throws IllegalStateException("Lost acknowledgment")
            coEvery { runs.recovery("run") } returns approvalRecovery("approval-two")
            coEvery { runs.reject("run", "approval-two") } returns Unit
            vm.onAction(decision(approved = true))
            advanceUntilIdle()
            val nextApproval = vm.state.value.pendingApproval

            assertEquals("approval-two", nextApproval?.approvalRequestId)
            vm.onAction(decision(approved = false, requestId = "approval-two"))
            advanceUntilIdle()
            coVerify(exactly = 1) { runs.reject("run", "approval-two") }
            coVerify(exactly = 0) { runs.approve("run", "approval-two") }
            assertFalse(vm.state.value.isSending)
            assertEquals(null, vm.state.value.activeRunId)
        }

    @Test
    fun `late cancellation cannot finish another conversation run state`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            val canceled = CompletableDeferred<Unit>()
            coEvery { runs.cancel("run") } coAnswers { canceled.await() }
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.CancelRun)
            runCurrent()
            vm.onAction(ChatsAction.NewChat)
            vm.onAction(ChatsAction.DraftChanged("Keep this draft"))
            coEvery { drafts.write(any()) } returns Unit
            canceled.complete(Unit)
            advanceUntilIdle()

            assertEquals("Keep this draft", vm.state.value.draft)
            assertEquals(null, vm.state.value.activeRunId)
            coVerify(exactly = 1) { runs.cancel("run") }
        }

    @Test
    fun `a stale card cannot approve or reject the latest request even when its ID is reused`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            val vm = viewModel()
            advanceUntilIdle()
            val displayed = requireNotNull(vm.state.value.pendingApproval)
            val oldPayload =
                Json.parseToJsonElement(
                    """[{"toolName":"schedule_mail_briefing","providerCallId":"brief","summary":"Check inbox",
                        "requestedPayloadPreview":{"provider":"google","providerAccountId":"work","timeZone":"UTC",
                        "localTime":"09:00","lookbackHours":24,"weekdaysOnly":true}}]""",
                )
            for (approved in listOf(true, false)) {
                val action = decision(approved)
                vm.onAction(action.copy(runId = "old-run"))
                vm.onAction(action.copy(reviewed = displayed.copy(approvalRequestId = "old-approval")))
                vm.onAction(action.copy(reviewed = displayed.copy(payload = oldPayload)))
            }
            advanceUntilIdle()

            coVerify(exactly = 0) { runs.approve(any(), any()) }
            coVerify(exactly = 0) { runs.reject(any(), any()) }
            assertEquals(displayed, vm.state.value.pendingApproval)
            assertFalse(vm.state.value.approvalSubmitting)
        }

    private fun decision(
        approved: Boolean,
        requestId: String = "approval-one",
    ) = ChatsAction.DecideApproval("run", requireNotNull(approvalRecovery(requestId).pendingApproval), approved)

    private fun stubApproval() {
        stubFoundation(listOf(conversation("one")))
        coEvery { runs.pendingRunId() } returns "run"
        coEvery { runs.recovery("run") } returns approvalRecovery("approval-one")
        coEvery { conversations.messages("one") } returns emptyList()
        coEvery { conversations.markRead(any(), any()) } returns Unit
    }

    @Test
    fun `reopening recovers pending approval only for its owning conversation`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            coEvery { conversations.messages("other") } returns emptyList()
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.BackToList)
            vm.onAction(ChatsAction.SelectConversation("other"))
            advanceUntilIdle()

            assertEquals("other", vm.state.value.selectedConversationId)
            assertEquals(null, vm.state.value.pendingApproval)
            assertEquals(null, vm.state.value.activeRunId)
            vm.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()
            assertEquals("one", vm.state.value.selectedConversationId)
            assertEquals("run", vm.state.value.activeRunId)

            val approval = vm.state.value.pendingApproval

            assertEquals("approval-one", approval?.approvalRequestId)
            coVerify(exactly = 0) { runs.approve(any(), any()) }
            coVerify(exactly = 0) { runStarter.start(any()) }
        }

    private fun approvalRecovery(requestId: String) =
        RunRecovery(
            Run("run", "one", RunStatus.WAITING_FOR_APPROVAL),
            1,
            emptyList(),
            PendingRunApproval(requestId, "Send the synthetic email", syntheticMailApprovalPayload()),
        )

    private fun completedRecovery() =
        RunRecovery(
            Run("run", "one", RunStatus.COMPLETED),
            2,
            listOf(RunContent("image", mediaId = "saved-image")),
            null,
        )

    @Test
    fun `completed image stays visible with terminal failure after background refresh`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { drafts.write(any()) } returns Unit
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { runStarter.start(any()) } returns ChatRunStart(conversation("one"), emptyList(), "run")
            every { runs.events("run", null) } returns
                flowOf(
                    RunEvent(
                        "message.tool_invocation.updated",
                        1,
                        Json.parseToJsonElement(
                            """{"toolInvocation":{"type":"tool_invocation","toolInvocationId":"image-call",
                                "functionName":"edit_image","status":"completed",
                                "displayResult":{"images":[{"mediaId":"saved-image"}]}}}""",
                        ),
                    ),
                    RunEvent("run.failed", 2, Json.parseToJsonElement("""{"errorMessage":"Assistant continuation failed"}""")),
                )
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.onAction(ChatsAction.DraftChanged("Edit this"))
            viewModel.onAction(ChatsAction.Send())
            advanceUntilIdle()

            coEvery { conversations.conversations() } throws IllegalStateException("list offline")
            viewModel.onAction(ChatsAction.RefreshConversations)
            advanceUntilIdle()
            assertTrue(viewModel.state.value.conversationListError != null)
            assertEquals("Assistant continuation failed", viewModel.state.value.errorMessage)
            assertFalse(viewModel.state.value.isSending)
            assertEquals(
                "completed",
                viewModel.state.value.streamedContent
                    .single()
                    .status,
            )
        }

    @Test
    fun `failed recovery retains the saved image and its failure without executing again`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { runs.pendingRunId() } returns "run"
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { runs.recovery("run") } returns
                RunRecovery(
                    Run("run", "one", RunStatus.FAILED, errorMessage = "Continuation failed"),
                    5,
                    listOf(RunContent("image", mediaId = "saved-image")),
                    null,
                )
            val viewModel = viewModel()
            advanceUntilIdle()

            assertEquals("Continuation failed", viewModel.state.value.errorMessage)
            assertEquals(
                "saved-image",
                viewModel.state.value.streamedContent
                    .single()
                    .mediaId,
            )
            assertFalse(viewModel.state.value.isSending)
        }

    @Test
    fun `late messages from an older selection cannot replace the active conversation`() =
        runTest(mainDispatcherRule.dispatcher) {
            val firstMessages = CompletableDeferred<List<ConversationMessage>>()
            val secondMessage = message("second-message", "second")
            stubFoundation(listOf(conversation("first"), conversation("second")))
            coEvery { conversations.messages("first") } coAnswers { firstMessages.await() }
            coEvery { conversations.messages("second") } returns listOf(secondMessage)
            coEvery { conversations.markRead(any(), any()) } returns Unit
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))

            viewModel.onAction(ChatsAction.SelectConversation("first"))
            runCurrent()
            viewModel.onAction(ChatsAction.SelectConversation("second"))
            advanceUntilIdle()

            firstMessages.complete(listOf(message("first-message", "first")))
            advanceUntilIdle()

            assertEquals("second", viewModel.state.value.selectedConversationId)
            assertEquals(listOf(secondMessage), viewModel.state.value.messages)
            assertEquals("second", activeConversation.conversationId.value)
        }

    @Test
    fun `active conversation follows visible chat owners instead of retained view model state`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.onAction(ChatsAction.ScreenVisibilityChanged("outgoing", true))
            viewModel.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()

            assertEquals("one", activeConversation.conversationId.value)

            viewModel.onAction(ChatsAction.ScreenVisibilityChanged("incoming", true))
            viewModel.onAction(ChatsAction.ScreenVisibilityChanged("outgoing", false))
            assertEquals("one", activeConversation.conversationId.value)

            viewModel.onAction(ChatsAction.ScreenVisibilityChanged("incoming", false))
            assertEquals(null, activeConversation.conversationId.value)

            viewModel.onAction(ChatsAction.ScreenVisibilityChanged("restored", true))
            assertEquals("one", activeConversation.conversationId.value)
        }

    @Test
    fun `repeated camera deep links each launch a fresh capture`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.onAction(ChatsAction.Initialize("chat/camera", requestGeneration = 1))
            runCurrent()
            val firstRequest = viewModel.state.value.cameraRequestKey
            viewModel.onAction(ChatsAction.Initialize("chat/camera", requestGeneration = 2))
            runCurrent()

            assertEquals(1, firstRequest)
            assertEquals(2, viewModel.state.value.cameraRequestKey)
        }

    @Test
    fun `pending recovery already in flight cannot overwrite an isolated library draft`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            val recovery = CompletableDeferred<RunRecovery>()
            coEvery { runs.pendingRunId() } returns "run"
            coEvery { runs.recovery("run") } coAnswers { recovery.await() }
            val vm = viewModel()
            runCurrent()
            coVerify(exactly = 1) { runs.recovery("run") }
            val image =
                com.gaiaframework.gaia.core.model
                    .SavedImageReference("library-image")
            vm.onAction(ChatsAction.BeginImageDraft(image))
            vm.onAction(ChatsAction.DraftChanged("Edit my selected image"))
            recovery.complete(approvalRecovery("stale-approval"))
            advanceUntilIdle()
            assertTrue(vm.state.value.isolatedDraft)
            assertEquals(null, vm.state.value.selectedConversationId)
            assertEquals(null, vm.state.value.activeRunId)
            assertEquals(null, vm.state.value.pendingApproval)
            assertEquals(listOf(image), vm.state.value.savedImages)
            assertEquals("Edit my selected image", vm.state.value.draft)
            coVerify(exactly = 0) { drafts.clear() }
        }

    @Test
    fun `cold recovery hydrates policy when the conversation list arrived first`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one").copy(delegationEnabled = true)))
            val recovery = CompletableDeferred<RunRecovery>()
            coEvery { runs.pendingRunId() } returns "run"
            coEvery { runs.recovery("run") } coAnswers { recovery.await() }
            val model = viewModel()
            runCurrent()
            assertEquals(null, model.state.value.selectedConversationId)
            assertEquals(1, model.state.value.conversations.size)
            recovery.complete(approvalRecovery("approval"))
            advanceUntilIdle()
            assertEquals("one", model.state.value.selectedConversationId)
            assertEquals(true, model.state.value.delegationEnabled)
        }

    @Test
    fun `early conversation selection hydrates delegation without overwriting a later choice`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            val pending = CompletableDeferred<List<ConversationSummary>>()
            coEvery { conversations.conversations() } coAnswers { pending.await() }
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            val model = viewModel()
            runCurrent()
            model.onAction(ChatsAction.SelectConversation("one"))
            runCurrent()
            pending.complete(listOf(conversation("one").copy(delegationEnabled = true)))
            advanceUntilIdle()
            assertEquals(true, model.state.value.delegationEnabled)
        }

    @Test
    fun `delegation save blocks Send and retains the draft after failure`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one").copy(delegationEnabled = true)))
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { drafts.write(any()) } returns Unit
            val pending = CompletableDeferred<Unit>()
            coEvery { conversations.updateDelegation("one", false) } coAnswers { pending.await() }
            coEvery { conversations.conversation("one") } returns conversation("one").copy(delegationEnabled = true)
            val model = viewModel()
            advanceUntilIdle()
            model.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()
            model.onAction(ChatsAction.DraftChanged("Retain this instruction"))
            model.onAction(ChatsAction.DelegationChanged(false))
            runCurrent()
            assertTrue(model.state.value.runWriteBlocked)
            model.onAction(ChatsAction.Send())
            runCurrent()
            coVerify(exactly = 0) { runStarter.start(any()) }
            pending.completeExceptionally(IllegalStateException("offline"))
            advanceUntilIdle()
            assertEquals("Retain this instruction", model.state.value.draft)
            assertFalse(model.state.value.delegationSaving)
            assertEquals(true, model.state.value.delegationEnabled)
        }

    @Test
    fun `late conversation list does not replace a newer delegation choice`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            val pending = CompletableDeferred<List<ConversationSummary>>()
            coEvery { conversations.conversations() } coAnswers { pending.await() }
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { conversations.updateDelegation("one", false) } returns Unit
            val model = viewModel()
            runCurrent()
            model.onAction(ChatsAction.SelectConversation("one"))
            model.onAction(ChatsAction.DelegationChanged(false))
            runCurrent()
            pending.complete(listOf(conversation("one").copy(delegationEnabled = true)))
            advanceUntilIdle()
            assertEquals(false, model.state.value.delegationEnabled)
        }

    @Test
    fun `pending delegation remains guarded across navigation and reconciles while away`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one").copy(delegationEnabled = true), conversation("two")))
            coEvery { conversations.messages(any()) } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { drafts.write(any()) } returns Unit
            val pending = CompletableDeferred<Unit>()
            coEvery { conversations.updateDelegation("one", false) } coAnswers { pending.await() }
            val model = viewModel()
            advanceUntilIdle()
            model.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()
            model.onAction(ChatsAction.DelegationChanged(false))
            runCurrent()
            model.onAction(ChatsAction.SelectConversation("two"))
            model.onAction(ChatsAction.SelectConversation("one"))
            runCurrent()
            assertTrue(model.state.value.delegationSaving)
            assertEquals(false, model.state.value.delegationEnabled)
            model.onAction(ChatsAction.DraftChanged("Wait for policy"))
            model.onAction(ChatsAction.Send())
            runCurrent()
            coVerify(exactly = 0) { runStarter.start(any()) }
            model.onAction(ChatsAction.SelectConversation("two"))
            pending.complete(Unit)
            advanceUntilIdle()
            assertEquals("two", model.state.value.selectedConversationId)
            model.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()
            assertFalse(model.state.value.delegationSaving)
            assertEquals(false, model.state.value.delegationEnabled)
        }

    @Test
    fun `completed policy saves fence stale lists while later canonical reads remain authoritative`() =
        runTest(mainDispatcherRule.dispatcher) {
            val original = conversation("one").copy(delegationEnabled = true)
            val state =
                MutableStateFlow(
                    ChatsUiState(
                        selectedConversationId = "one",
                        conversations = listOf(original),
                        delegationEnabled = false,
                        delegationSaving = true,
                    ),
                )
            coEvery { conversations.updateDelegation("one", false) } returns Unit
            val updater = ChatDelegationUpdater(conversations)
            val beforeSave = updater.revision
            updater.update(this, state, false)
            runCurrent()
            assertFalse(updater.reconcile(listOf(original), beforeSave).single().delegationEnabled)
            assertTrue(updater.reconcile(listOf(original), updater.revision).single().delegationEnabled)
        }

    @Test
    fun `list refresh keeps conversations and draft visible and retries a failed fetch`() =
        runTest(mainDispatcherRule.dispatcher) {
            val original = conversation("one")
            stubFoundation(listOf(original))
            coEvery { drafts.write(any()) } returns Unit
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("Keep this draft"))
            val response = CompletableDeferred<List<ConversationSummary>>()
            coEvery { conversations.conversations() } coAnswers { response.await() }
            vm.onAction(ChatsAction.RefreshConversations)
            vm.onAction(ChatsAction.RefreshConversations)
            runCurrent()
            assertTrue(vm.state.value.isLoading)
            assertEquals(listOf(original), vm.state.value.conversations)
            coVerify(exactly = 2) { conversations.conversations() }
            response.completeExceptionally(IllegalStateException("offline"))
            advanceUntilIdle()
            assertFalse(vm.state.value.isLoading)
            assertTrue(vm.state.value.conversationListError != null)
            assertEquals(null, vm.state.value.errorMessage)
            assertEquals("Keep this draft", vm.state.value.draft)
            assertEquals(listOf(original), vm.state.value.conversations)
            coEvery { conversations.conversations() } returns listOf(original.copy(title = "Updated"))
            vm.onAction(ChatsAction.RefreshConversations)
            advanceUntilIdle()
            assertEquals(null, vm.state.value.conversationListError)
            assertEquals(
                "Updated",
                vm.state.value.conversations
                    .single()
                    .title,
            )
        }

    @Test
    fun `failed deletion keeps the conversation and exposes a retryable list error`() =
        runTest(mainDispatcherRule.dispatcher) {
            val item = conversation("one")
            stubFoundation(listOf(item))
            coEvery { conversations.delete(item.id) } throws IllegalStateException("offline")
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.RequestDelete(item))
            vm.onAction(ChatsAction.ConfirmDelete)
            advanceUntilIdle()
            assertEquals(listOf(item), vm.state.value.conversations)
            assertEquals(null, vm.state.value.deleteCandidate)
            assertEquals(null, vm.state.value.errorMessage)
            assertTrue(vm.state.value.conversationListError != null)
            vm.onAction(ChatsAction.RefreshConversations)
            advanceUntilIdle()
            assertEquals(null, vm.state.value.conversationListError)
            coVerify(exactly = 1) { conversations.delete(item.id) }
        }

    @Test
    fun `only accepted live input leaves the older reading position and fetches the actual tail`() =
        runTest(mainDispatcherRule.dispatcher) {
            val chat = conversation("one").copy(messagePagingSupported = true, lastReadMessageSequence = 2)
            stubFoundation(listOf(chat))
            val repository = mockk<PagedChats>()
            val old = message("old", chat.id)
            val latest = message("latest", chat.id).copy(sequence = 2)
            val tail = MessagePage(listOf(latest), latest = 2)
            val voices = MutableStateFlow(VoiceSessionState())
            every { voiceSessions.state } returns voices
            coEvery { drafts.write(any()) } returns Unit
            coEvery { drafts.clear() } returns Unit
            coEvery { repository.conversations() } returns listOf(chat)
            coEvery { repository.page(chat.id, PageRequest(around = old.id)) } returns
                MessagePage(listOf(old), newer = "next", latest = 2, atLatest = false)
            coEvery { repository.page(chat.id, PageRequest()) } returns tail

            val vm = viewModel(repository)
            advanceUntilIdle()
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))
            vm.onAction(ChatsAction.Initialize("chat/one?messageId=old"))
            advanceUntilIdle()
            assertEquals(listOf(old), vm.state.value.messages)
            vm.onAction(ChatsAction.Viewed(chat.id, setOf(old.id)))
            voices.value = VoiceSessionState(live = true, conversationId = chat.id, connection = VoiceConnectionState.ACTIVE)
            coEvery { voiceSessions.sendInput(any(), any(), any()) } throws IOException("Offline")
            vm.onAction(ChatsAction.DraftChanged("Send to call"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            assertEquals("Send to call", vm.state.value.draft)
            assertEquals(0, vm.state.value.window.latestRequest)
            assertEquals(listOf(old), vm.state.value.messages)

            coEvery { voiceSessions.sendInput(any(), any(), any()) } returns Unit
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            assertEquals("", vm.state.value.draft)
            assertEquals(listOf(latest), vm.state.value.messages)
            assertNull(vm.state.value.sourceMessageId)
            assertEquals(1, vm.state.value.window.latestRequest)
            coVerify(exactly = 1) { repository.page(chat.id, PageRequest()) }
        }

    private interface PagedChats :
        ConversationRepository,
        ConversationHistory

    private fun viewModel(
        chatRepository: ConversationRepository = conversations,
        code: CodeSessions? = null,
    ) = ChatsViewModel(
        dependencies =
            ChatDependencies(
                conversations = chatRepository,
                runs = runs,
                drafts = drafts,
                assistants = assistants,
                settings = settings,
                speech = speech,
                code = code,
            ),
        runStarter = runStarter,
        activeConversation = activeConversation,
        userEvents = userEvents,
        voice = ChatVoiceCoordinator(voiceSessions),
    )

    private fun stubFoundation(values: List<ConversationSummary>) {
        coEvery { drafts.clearIfMatches(any()) } returns Unit
        coEvery { drafts.read() } returns ChatDraft(null, "")
        coEvery { conversations.conversations() } returns values
        coEvery { assistants.assistants() } returns emptyList()
        coEvery { runs.pendingRunId() } returns null
        coEvery { runs.pendingRunId(any()) } returns null
        every {
            settings.settings
        } returns
            MutableStateFlow(
                AppSettings(
                    model = "configured-model",
                    instructions = "Be concise",
                ),
            )
        every { speech.playbackActive } returns MutableStateFlow(false)
        every { userEvents.events } returns MutableSharedFlow<UserEvent>()
        every { voiceSessions.state } returns MutableStateFlow(VoiceSessionState())
    }
}

private fun conversation(id: String) =
    ConversationSummary(
        id = id,
        title = "Conversation $id",
        model = "configured-model",
        createdAt = null,
        lastActivityAt = null,
        hasUnread = false,
        latestMessageSequence = null,
        lastReadMessageSequence = null,
        instructions = null,
        assistantId = null,
    )

private fun message(
    id: String,
    conversationId: String,
) = ConversationMessage(
    id = id,
    sequence = 1,
    role = "assistant",
    name = null,
    content = listOf(RunContent(type = "text", text = id)),
    timestamp = null,
    conversationId = conversationId,
)
