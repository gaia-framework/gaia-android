package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ChatDraftStore
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.UserEvent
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ChatsPendingRunDiscoveryTest {
    @Test
    fun `visible approval observes external rejection and retains the unsent draft without a decision write`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            coEvery { drafts.write(any()) } returns Unit
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("preserve local text"))
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))
            runCurrent()
            coEvery { runs.recovery("run") } returns RunRecovery(Run("run", "one", RunStatus.COMPLETED), 7, emptyList(), null)

            advanceTimeBy(5_000)
            runCurrent()

            assertEquals(null, vm.state.value.pendingApproval)
            assertEquals(null, vm.state.value.activeRunId)
            assertFalse(vm.state.value.runWriteBlocked)
            assertEquals("preserve local text", vm.state.value.draft)
            coVerify(exactly = 2) { runs.recovery("run") }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
            coVerify(exactly = 0) { runs.reject(any(), any()) }
            coVerify(exactly = 0) { runStarter.start(any()) }
        }

    @Test
    fun `external approval resumes events from canonical sequence and finishes the receipt`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))
            runCurrent()
            coEvery { runs.recovery("run") } returns RunRecovery(Run("run", "one", RunStatus.RUNNING), 7, emptyList(), null)
            every { runs.events("run", 7) } returns flowOf(RunEvent("run.completed", 8, null))

            advanceTimeBy(5_000)
            runCurrent()

            assertEquals(null, vm.state.value.pendingApproval)
            assertFalse(vm.state.value.runWriteBlocked)
            io.mockk.verify(exactly = 1) { runs.events("run", 7) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
            coVerify(exactly = 0) { runs.reject(any(), any()) }
        }

    @Test
    fun `canonical successor approval replaces the old target without resubscribing paused events`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals("run" to "approval-one", vm.state.value.approvalTarget())
            coEvery { runs.recovery("run") } returns approvalRecovery("approval-two")
            advanceTimeBy(5_000)
            runCurrent()

            assertEquals("run" to "approval-two", vm.state.value.approvalTarget())
            io.mockk.verify(exactly = 0) { runs.events(any(), any()) }
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", false))
            runCurrent()
        }

    @Test
    fun `failed approval observation removes stale controls and requires explicit recovery`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))
            runCurrent()
            coEvery { runs.recovery("run") } throws IOException("private response")
            advanceTimeBy(5_000)
            runCurrent()

            assertEquals(null, vm.state.value.pendingApproval)
            assertEquals(null, vm.state.value.approvalTarget())
            assertTrue(vm.state.value.approvalRecoveryRequired)
            assertTrue(vm.state.value.runWriteBlocked)
            assertFalse(
                vm.state.value.errorMessage
                    .orEmpty()
                    .contains("private"),
            )
            coEvery { runs.recovery("run") } returns approvalRecovery("approval-two")
            vm.onAction(ChatsAction.RecoverApproval)
            runCurrent()
            assertEquals("run" to "approval-two", vm.state.value.approvalTarget())
            vm.onAction(ChatsAction.ScreenVisibilityChanged("screen", false))
            runCurrent()
        }

    @Test
    fun `a foreign local run cannot release send after the selected conversation lookup fails`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one"), conversation("two")))
            val vm = viewModel()
            advanceUntilIdle()
            coEvery { runs.pendingRunId() } returns "run"
            coEvery { runs.pendingRunId("two") } throws IOException("unavailable")
            coEvery { runs.recovery("run") } returns approvalRecovery("approval-one")
            coEvery { drafts.write(any()) } returns Unit

            vm.onAction(ChatsAction.SelectConversation("two"))
            advanceUntilIdle()
            vm.onAction(ChatsAction.DraftChanged("preserve this message"))
            vm.onAction(ChatsAction.Send())
            advanceUntilIdle()
            assertEquals("two", vm.state.value.selectedConversationId)
            assertTrue(vm.state.value.runDiscoveryFailed)
            assertTrue(vm.state.value.runWriteBlocked)
            assertEquals(null, vm.state.value.pendingApproval)
            coVerify(exactly = 0) { runStarter.start(any()) }

            coEvery { runs.pendingRunId("two") } returns null
            vm.onAction(ChatsAction.RecoverApproval)
            advanceUntilIdle()
            assertFalse(vm.state.value.runWriteBlocked)
            assertFalse(vm.state.value.runDiscoveryFailed)
            assertEquals("preserve this message", vm.state.value.draft)
        }

    @Test
    fun `selecting a conversation blocks send synchronously through suspended discovery`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { drafts.write(any()) } returns Unit
            val discovery = CompletableDeferred<String?>()
            coEvery { runs.pendingRunId("one") } coAnswers { discovery.await() }
            val vm = viewModel()
            advanceUntilIdle()

            vm.onAction(ChatsAction.SelectConversation("one"))
            vm.onAction(ChatsAction.DraftChanged("preserve this message"))
            vm.onAction(ChatsAction.Send())
            assertTrue(vm.state.value.runWriteBlocked)
            runCurrent()
            vm.onAction(ChatsAction.Send())
            coVerify(exactly = 0) { runStarter.start(any()) }

            discovery.complete(null)
            advanceUntilIdle()
            assertFalse(vm.state.value.runWriteBlocked)
            assertEquals("preserve this message", vm.state.value.draft)
        }

    @Test
    fun `suspended canonical recovery cannot race a new send and replace its state`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { drafts.write(any()) } returns Unit
            coEvery { runs.pendingRunId("one") } returns "run"
            val recovery = CompletableDeferred<RunRecovery>()
            coEvery { runs.recovery("run") } coAnswers { recovery.await() }
            val vm = viewModel()
            advanceUntilIdle()

            vm.onAction(ChatsAction.SelectConversation("one"))
            runCurrent()
            vm.onAction(ChatsAction.DraftChanged("preserve this message"))
            vm.onAction(ChatsAction.Send())
            runCurrent()
            coVerify(exactly = 0) { runStarter.start(any()) }

            recovery.complete(approvalRecovery("approval-one"))
            advanceUntilIdle()
            assertEquals("run", vm.state.value.activeRunId)
            assertEquals(
                "approval-one",
                vm.state.value.pendingApproval
                    ?.approvalRequestId,
            )
            assertEquals("preserve this message", vm.state.value.draft)
            coVerify(exactly = 0) { runStarter.start(any()) }
        }

    @Test
    fun `failed discovery keeps writes blocked until an explicit read succeeds`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { runs.pendingRunId("one") } throws IOException("unavailable")
            val vm = viewModel()
            advanceUntilIdle()

            vm.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()
            assertTrue(vm.state.value.runWriteBlocked)
            assertTrue(vm.state.value.needsRunRecovery)

            coEvery { runs.pendingRunId("one") } returns null
            vm.onAction(ChatsAction.RecoverApproval)
            advanceUntilIdle()
            assertFalse(vm.state.value.runWriteBlocked)
            coVerify(exactly = 0) { runStarter.start(any()) }
        }

    @Test
    fun `explicit list refresh discovers new titles without changing the selected conversation or draft`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { drafts.write(any()) } returns Unit
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.SelectConversation("one"))
            vm.onAction(ChatsAction.DraftChanged("preserve local text"))
            vm.onAction(ChatsAction.BackToList)
            advanceUntilIdle()
            coEvery { conversations.conversations() } returns listOf(conversation("new"), conversation("one"))
            vm.onAction(ChatsAction.Refresh)
            advanceUntilIdle()
            assertEquals(
                "new",
                vm.state.value.conversations
                    .first()
                    .id,
            )
            assertEquals("one", vm.state.value.selectedConversationId)
            assertEquals("preserve local text", vm.state.value.draft)
            assertEquals(true, vm.state.value.showConversationList)
            coVerify(exactly = 0) { runs.create(any()) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
        }

    @Test
    fun `ordinary conversation selection discovers another client's pending approval after recreation`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { runs.pendingRunId("one") } returns "run"
            coEvery { runs.recovery("run") } returns approvalRecovery("approval-one")
            repeat(2) {
                val vm = viewModel()
                advanceUntilIdle()
                vm.onAction(ChatsAction.SelectConversation("one"))
                advanceUntilIdle()
                assertEquals(
                    "approval-one",
                    vm.state.value.pendingApproval
                        ?.approvalRequestId,
                )
                assertEquals("run" to "approval-one", vm.state.value.approvalTarget(approved = true))
            }
            coVerify(exactly = 2) { runs.pendingRunId("one") }
            coVerify(exactly = 0) { runs.create(any()) }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
        }

    @Test
    fun `unavailable conversation discovery preserves local recovery without replaying a decision`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { runs.pendingRunId("one") } throws IOException("offline")
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()
            assertEquals(
                "approval-one",
                vm.state.value.pendingApproval
                    ?.approvalRequestId,
            )
            coVerify(exactly = 0) { runs.approve(any(), any()) }
        }

    @Test
    fun `late conversation discovery cannot bind after navigation or recover a foreign conversation`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one"), conversation("two")))
            coEvery { conversations.messages(any()) } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            val discovery = CompletableDeferred<String?>()
            coEvery { runs.pendingRunId("one") } coAnswers { discovery.await() }
            coEvery { runs.pendingRunId("two") } returns "foreign"
            coEvery { runs.recovery("foreign") } returns approvalRecovery("foreign-approval")
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.SelectConversation("one"))
            runCurrent()
            vm.onAction(ChatsAction.SelectConversation("two"))
            advanceUntilIdle()
            discovery.complete("late")
            advanceUntilIdle()
            assertEquals("two", vm.state.value.selectedConversationId)
            assertEquals(null, vm.state.value.pendingApproval)
            coVerify(exactly = 0) { runs.recovery("late") }
            coVerify(exactly = 0) { runs.approve(any(), any()) }
        }

    @Test
    fun `explicit linked run is not replaced by conversation discovery`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            coEvery { runs.recovery("run") } returns approvalRecovery("approval-one")
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.Initialize("chat/one?runId=run"))
            advanceUntilIdle()
            assertEquals(
                "approval-one",
                vm.state.value.pendingApproval
                    ?.approvalRequestId,
            )
            coVerify(exactly = 0) { runs.pendingRunId("one") }
        }

    @Test
    fun `local fallback from another conversation cannot install its approval`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubApproval()
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.SelectConversation("two"))
            advanceUntilIdle()
            assertEquals("two", vm.state.value.selectedConversationId)
            assertEquals(null, vm.state.value.activeRunId)
            assertEquals(null, vm.state.value.pendingApproval)
            coVerify(exactly = 0) { runs.approve(any(), any()) }
        }

    @Test
    fun `cancelled discovery does not recover or expose an error`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one")))
            coEvery { runs.pendingRunId("one") } throws CancellationException("cancelled")
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()
            assertEquals(null, vm.state.value.pendingApproval)
            assertEquals(null, vm.state.value.errorMessage)
            coVerify(exactly = 0) { runs.recovery(any()) }
        }

    @Test
    fun `foundation combines conversations settings and assistants`() =
        runTest(mainDispatcherRule.dispatcher) {
            val conversation = conversation("one")
            stubFoundation(listOf(conversation))

            val viewModel = viewModel()
            advanceUntilIdle()

            assertEquals(listOf(conversation), viewModel.state.value.conversations)
            assertEquals("configured-model", viewModel.state.value.selectedModel)
            assertEquals("Be concise", viewModel.state.value.instructions)
            assertFalse(viewModel.state.value.isLoading)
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

    private fun viewModel() =
        ChatsViewModel(
            ChatDependencies(conversations, runs, drafts, assistants, settings, speech),
            runStarter,
            ActiveConversationTracker(),
            userEvents,
            voice = ChatVoiceCoordinator(voiceSessions),
        )

    private fun stubFoundation(values: List<ConversationSummary>) {
        coEvery { drafts.read() } returns ChatDraft(null, "")
        coEvery { conversations.conversations() } returns values
        coEvery { conversations.messages(any()) } returns emptyList()
        coEvery { conversations.markRead(any(), any()) } returns Unit
        coEvery { assistants.assistants() } returns emptyList()
        coEvery { runs.pendingRunId() } returns null
        coEvery { runs.pendingRunId(any()) } returns null
        every { settings.settings } returns MutableStateFlow(AppSettings(model = "configured-model", instructions = "Be concise"))
        every { speech.playbackActive } returns MutableStateFlow(false)
        every { userEvents.events } returns MutableSharedFlow<UserEvent>()
        every { voiceSessions.state } returns MutableStateFlow(VoiceSessionState())
    }

    private fun stubApproval() {
        stubFoundation(listOf(conversation("one")))
        coEvery { runs.pendingRunId() } returns "run"
        coEvery { runs.recovery("run") } returns approvalRecovery("approval-one")
    }

    private fun approvalRecovery(id: String) =
        RunRecovery(
            Run("run", "one", RunStatus.WAITING_FOR_APPROVAL),
            1,
            emptyList(),
            PendingRunApproval(id, "Review the synthetic email", syntheticMailApprovalPayload()),
        )

    private fun conversation(id: String) =
        ConversationSummary(
            id,
            "Conversation $id",
            "configured-model",
            null,
            null,
            false,
            null,
            null,
            null,
            null,
        )
}
