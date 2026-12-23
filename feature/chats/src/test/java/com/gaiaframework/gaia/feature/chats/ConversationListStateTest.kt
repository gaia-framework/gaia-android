package com.gaiaframework.gaia.feature.chats

import androidx.lifecycle.SavedStateHandle
import com.gaiaframework.gaia.core.domain.chat.ChatDraftStore
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.RunContent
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
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationListStateTest {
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
    fun `deletion requires confirmation and cancellation preserves the conversation`() =
        runTest(mainDispatcherRule.dispatcher) {
            val candidate = conversation("one")
            stubFoundation(listOf(candidate))
            coEvery { conversations.delete("one") } returns Unit
            val vm = viewModel()
            advanceUntilIdle()

            vm.onAction(ChatsAction.RequestDelete(candidate))
            advanceUntilIdle()
            coVerify(exactly = 0) { conversations.delete(any()) }
            vm.onAction(ChatsAction.DismissDelete)
            vm.onAction(ChatsAction.ConfirmDelete)
            advanceUntilIdle()
            assertEquals(listOf(candidate), vm.state.value.conversations)
            coVerify(exactly = 0) { conversations.delete(any()) }

            vm.onAction(ChatsAction.RequestDelete(candidate))
            vm.onAction(ChatsAction.ConfirmDelete)
            advanceUntilIdle()
            assertTrue(
                vm.state.value.conversations
                    .isEmpty(),
            )
            coVerify(exactly = 1) { conversations.delete("one") }
        }

    @Test
    fun `remote deletion removes a minimized owner and preserves other delete prompts despite a stale read`() =
        runTest(mainDispatcherRule.dispatcher) {
            val owner = conversation("owner")
            val other = conversation("other")
            val events = MutableSharedFlow<UserEvent>()
            stubFoundation(listOf(owner, other))
            every { userEvents.events } returns events
            val vm = viewModel()
            advanceUntilIdle()
            val stale = CompletableDeferred<List<ConversationSummary>>()
            coEvery { conversations.conversations() } coAnswers { stale.await() }
            vm.onAction(ChatsAction.Refresh)
            vm.onAction(ChatsAction.RequestDelete(other))
            runCurrent()
            val payload = JsonObject(mapOf("conversationId" to JsonPrimitive(owner.id)))
            events.emit(UserEvent("conversation", "conversation.deleted", 7, payload, replayed = true))
            runCurrent()
            stale.complete(listOf(owner, other))
            advanceUntilIdle()
            assertEquals(listOf(other), vm.state.value.conversations)
            assertEquals(other, vm.state.value.deleteCandidate)
            coVerify(exactly = 0) { conversations.delete(any()) }
        }

    @Test
    fun `a delayed refresh cannot restore a successfully deleted conversation`() =
        runTest(mainDispatcherRule.dispatcher) {
            val candidate = conversation("one")
            val retained = conversation("two")
            val stale = CompletableDeferred<List<ConversationSummary>>()
            stubFoundation(listOf(candidate, retained))
            coEvery { conversations.delete(candidate.id) } returns Unit
            val vm = viewModel()
            advanceUntilIdle()
            coEvery { conversations.conversations() } coAnswers { stale.await() }

            vm.onAction(ChatsAction.Refresh)
            runCurrent()
            assertTrue(vm.state.value.isLoading)
            vm.onAction(ChatsAction.RequestDelete(candidate))
            vm.onAction(ChatsAction.ConfirmDelete)
            runCurrent()
            assertEquals(listOf(retained), vm.state.value.conversations)
            assertFalse(vm.state.value.isLoading)

            stale.complete(listOf(candidate, retained))
            advanceUntilIdle()
            assertEquals(listOf(retained), vm.state.value.conversations)
            assertFalse(vm.state.value.isLoading)
            coVerify(exactly = 1) { conversations.delete(candidate.id) }
        }

    @Test
    fun `opening unread messages refreshes acknowledged state before returning to the list`() =
        runTest(mainDispatcherRule.dispatcher) {
            val unread = conversation("one").copy(hasUnread = true, latestMessageSequence = 1)
            val read = unread.copy(hasUnread = false, lastReadMessageSequence = 1)
            stubFoundation(listOf(unread))
            coEvery { conversations.conversations() } returnsMany listOf(listOf(unread), listOf(read))
            coEvery { conversations.messages("one", any()) } returns listOf(message("message", "one"))
            coEvery { conversations.markRead("one", 1) } returns Unit
            val vm = viewModel()
            advanceUntilIdle()

            vm.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()
            coVerify(exactly = 0) { conversations.markRead(any(), any()) }
            vm.onAction(ChatsAction.ScreenVisibilityChanged("chats", true))
            vm.onAction(ChatsAction.Viewed("one", setOf("message")))
            advanceUntilIdle()
            vm.onAction(ChatsAction.BackToList)

            assertFalse(
                vm.state.value.conversations
                    .single()
                    .hasUnread,
            )
            assertEquals(
                1L,
                vm.state.value.conversations
                    .single()
                    .lastReadMessageSequence,
            )
            coVerify(exactly = 1) { conversations.markRead("one", 1) }
        }

    @Test
    fun `failed read acknowledgments leave the conversation unread`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one").copy(hasUnread = true, latestMessageSequence = 1)))
            coEvery { conversations.messages("one", any()) } returns listOf(message("message", "one"))
            coEvery { conversations.markRead("one", 1) } throws IllegalStateException("offline")
            val vm = viewModel()
            advanceUntilIdle()

            vm.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()
            coVerify(exactly = 0) { conversations.markRead(any(), any()) }
            vm.onAction(ChatsAction.ScreenVisibilityChanged("chats", true))
            vm.onAction(ChatsAction.Viewed("one", setOf("message")))
            advanceUntilIdle()
            vm.onAction(ChatsAction.BackToList)

            assertTrue(
                vm.state.value.conversations
                    .single()
                    .hasUnread,
            )
            coVerify(exactly = 1) { conversations.conversations() }
        }

    @Test
    fun `a newer message remains unread after acknowledging the loaded sequence`() =
        runTest(mainDispatcherRule.dispatcher) {
            val unread = conversation("one").copy(hasUnread = true, latestMessageSequence = 1)
            stubFoundation(listOf(unread))
            coEvery { conversations.conversations() } returnsMany
                listOf(listOf(unread), listOf(unread.copy(latestMessageSequence = 2, lastReadMessageSequence = 1)))
            coEvery { conversations.messages("one", any()) } returns listOf(message("message", "one"))
            coEvery { conversations.markRead("one", 1) } returns Unit
            val vm = viewModel()
            advanceUntilIdle()

            vm.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()
            coVerify(exactly = 0) { conversations.markRead(any(), any()) }
            vm.onAction(ChatsAction.ScreenVisibilityChanged("chats", true))
            vm.onAction(ChatsAction.Viewed("one", setOf("message")))
            advanceUntilIdle()

            assertTrue(
                vm.state.value.conversations
                    .single()
                    .hasUnread,
            )
            assertEquals(
                2L,
                vm.state.value.conversations
                    .single()
                    .latestMessageSequence,
            )
            coVerify(exactly = 1) { conversations.markRead("one", 1) }
        }

    @Test
    fun `an older list response cannot restore unread after the acknowledged refresh`() =
        runTest(mainDispatcherRule.dispatcher) {
            val unread = conversation("one").copy(hasUnread = true, latestMessageSequence = 1)
            val stale = CompletableDeferred<List<ConversationSummary>>()
            stubFoundation(listOf(unread))
            val vm = viewModel()
            advanceUntilIdle()
            coEvery { conversations.conversations() } coAnswers { stale.await() }
            vm.onAction(ChatsAction.Refresh)
            runCurrent()
            coEvery { conversations.conversations() } returns listOf(unread.copy(hasUnread = false, lastReadMessageSequence = 1))
            coEvery { conversations.messages("one", any()) } returns listOf(message("message", "one"))
            coEvery { conversations.markRead("one", 1) } returns Unit

            vm.onAction(ChatsAction.SelectConversation("one"))
            runCurrent()
            coVerify(exactly = 0) { conversations.markRead(any(), any()) }
            vm.onAction(ChatsAction.ScreenVisibilityChanged("chats", true))
            vm.onAction(ChatsAction.Viewed("one", setOf("message")))
            runCurrent()
            stale.complete(listOf(unread))
            advanceUntilIdle()

            assertFalse(
                vm.state.value.conversations
                    .single()
                    .hasUnread,
            )
        }

    @Test
    fun `messages without a sequence never acknowledge unseen messages`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubFoundation(listOf(conversation("one").copy(hasUnread = true)))
            coEvery { conversations.messages("one", any()) } returns listOf(message("message", "one").copy(sequence = null))
            val vm = viewModel()
            advanceUntilIdle()

            vm.onAction(ChatsAction.SelectConversation("one"))
            advanceUntilIdle()
            coVerify(exactly = 0) { conversations.markRead(any(), any()) }
            vm.onAction(ChatsAction.ScreenVisibilityChanged("chats", true))
            vm.onAction(ChatsAction.Viewed("one", setOf("message")))
            advanceUntilIdle()

            assertTrue(
                vm.state.value.conversations
                    .single()
                    .hasUnread,
            )
            coVerify(exactly = 0) { conversations.markRead(any(), any()) }
        }

    @Test
    fun `recreating a reader restores the stable anchor without saving message content`() =
        runTest(mainDispatcherRule.dispatcher) {
            val saved = SavedStateHandle()
            stubFoundation(listOf(conversation("one").copy(lastReadMessageSequence = 2)))
            val rows = listOf(message("first", "one"), message("last", "one").copy(sequence = 2))
            coEvery { conversations.messages("one", any()) } returns rows
            val reader = viewModel(saved)
            advanceUntilIdle()
            reader.onAction(ChatsAction.SelectConversation("one"))
            reader.onAction(ChatsAction.ScreenVisibilityChanged("screen", true))
            advanceUntilIdle()
            reader.onAction(ChatsAction.Viewed("one", setOf("first")))
            assertEquals(setOf(READING_CHAT, READING_ANCHOR), saved.keys())
            val recreated = SavedStateHandle(saved.keys().associateWith { saved.get<String>(it) })
            coEvery { drafts.read() } returns ChatDraft("one", "Editable thought")
            val restored = viewModel(recreated)
            restored.onAction(ChatsAction.Initialize(null))
            advanceUntilIdle()
            assertEquals("first", restored.state.value.restoreAnchor)
            assertEquals("one", restored.state.value.selectedConversationId)
            assertEquals("Editable thought", restored.state.value.draft)
            coVerify(exactly = 0) { conversations.markRead(any(), any()) }
        }

    private fun viewModel(savedState: SavedStateHandle = SavedStateHandle()) =
        ChatsViewModel(
            dependencies =
                ChatDependencies(
                    conversations = conversations,
                    savedState = savedState,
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
}
