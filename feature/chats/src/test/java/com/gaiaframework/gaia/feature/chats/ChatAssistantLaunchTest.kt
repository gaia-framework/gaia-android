package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ChatDraftStore
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.notifications.ActiveConversationTracker
import com.gaiaframework.gaia.core.realtime.VoiceSessionController
import com.gaiaframework.gaia.core.realtime.VoiceSessionState
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatAssistantLaunchTest {
    @Test
    fun `repeated user launches refresh inherited permission but repeating one event preserves its override`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            val assistant = Assistant("assistant", "Assistant", null, "model", "Instructions")
            coEvery { assistants.assistant("assistant") } returns assistant
            coEvery { drafts.write(any()) } returns Unit
            val vm = viewModel()
            advanceUntilIdle()
            val first = ChatsAction.Initialize("chat/new?assistantId=assistant", requestGeneration = 1)
            vm.onAction(first)
            advanceUntilIdle()
            vm.onAction(ChatsAction.DelegationChanged(false))
            vm.onAction(ChatsAction.DraftChanged("Retained draft"))
            vm.onAction(first)
            advanceUntilIdle()
            assertEquals(false, vm.state.value.delegationEnabled)
            assertEquals("Retained draft", vm.state.value.draft)
            coVerify(exactly = 1) { assistants.assistant("assistant") }
            coEvery { assistants.assistant("assistant") } returns assistant.copy(delegationEnabled = true)
            vm.onAction(first.copy(requestGeneration = 2))
            advanceUntilIdle()
            assertEquals(null, vm.state.value.delegationEnabled)
            assertEquals(true, vm.state.value.assistantDelegationEnabled)
            coVerify(exactly = 2) { assistants.assistant("assistant") }
            coVerify(exactly = 0) { runStarter.start(any()) }
        }

    @Test
    fun `cross screen Assistant launch reloads permission before Send and hydrates the created Conversation policy`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(emptyList())
            val initial = Assistant("assistant", "Assistant", null, "model", "Instructions")
            coEvery { assistants.assistants() } returns listOf(initial)
            val policy = CompletableDeferred<Assistant>()
            coEvery { assistants.assistant("assistant") } coAnswers { policy.await() }
            coEvery { drafts.write(any()) } returns Unit
            val started = CompletableDeferred<ChatRunStart>()
            coEvery { runStarter.start(any()) } coAnswers { started.await() }
            val vm = viewModel()
            advanceUntilIdle()
            vm.onAction(ChatsAction.Initialize("chat/new?assistantId=assistant"))
            vm.onAction(ChatsAction.DraftChanged("Task"))
            vm.onAction(ChatsAction.Send())
            runCurrent()
            coVerify(exactly = 0) { runStarter.start(any()) }
            policy.complete(initial.copy(delegationEnabled = true))
            runCurrent()
            assertEquals(true, vm.state.value.assistantDelegationEnabled)
            assertEquals(null, vm.state.value.delegationEnabled)
            vm.onAction(ChatsAction.Send())
            runCurrent()
            every { runs.events("run", null) } returns flowOf(RunEvent("run.completed", 1, Json.parseToJsonElement("{}")))
            coEvery { conversations.messages("one") } returns emptyList()
            coEvery { conversations.markRead(any(), any()) } returns Unit
            started.complete(
                ChatRunStart(
                    conversation("one").copy(assistantId = "assistant", delegationEnabled = true),
                    emptyList(),
                    "run",
                ),
            )
            runCurrent()
            assertEquals(true, vm.state.value.delegationEnabled)
            assertEquals("assistant", vm.state.value.selectedAssistantId)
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

    private fun viewModel() =
        ChatsViewModel(
            dependencies =
                ChatDependencies(
                    conversations = conversations,
                    runs = runs,
                    drafts = drafts,
                    assistants = assistants,
                    settings = settings,
                    speech = speech,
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
}
