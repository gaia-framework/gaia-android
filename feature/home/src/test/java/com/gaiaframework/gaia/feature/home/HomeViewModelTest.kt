package com.gaiaframework.gaia.feature.home

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.core.model.UserEvent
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    @Test
    fun `explicit refresh discovers new conversations and gates duplicate presses while loading`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { conversations.conversations() } returns listOf(conversation(1))
            coEvery { notifications.notifications() } returns emptyList()
            val viewModel = HomeViewModel(conversations, notifications, userEvents)
            advanceUntilIdle()
            assertEquals(
                "conversation-1",
                viewModel.state.value.recent
                    .single()
                    .id,
            )
            val refreshResult = CompletableDeferred<List<ConversationSummary>>()
            coEvery { conversations.conversations() } coAnswers { refreshResult.await() }
            connected.value = true
            viewModel.refresh()
            assertTrue(viewModel.state.value.loading)
            viewModel.refresh()
            runCurrent()
            coVerify(exactly = 2) { conversations.conversations() }
            assertEquals(
                "conversation-1",
                viewModel.state.value.recent
                    .single()
                    .id,
            )
            refreshResult.complete(listOf(conversation(2)))
            advanceUntilIdle()
            assertEquals(
                "conversation-2",
                viewModel.state.value.recent
                    .single()
                    .id,
            )
            assertFalse(viewModel.state.value.loading)
            assertTrue(viewModel.state.value.connected)
            coVerify(exactly = 2) { conversations.conversations() }
        }

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var conversations: ConversationRepository
    private lateinit var notifications: NotificationRepository
    private lateinit var userEvents: UserEventRepository
    private lateinit var events: MutableSharedFlow<UserEvent>
    private lateinit var connected: MutableStateFlow<Boolean>

    @Before
    fun setUp() {
        conversations = mockk()
        notifications = mockk()
        userEvents = mockk()
        events = MutableSharedFlow(extraBufferCapacity = 1)
        connected = MutableStateFlow(false)
        every { userEvents.events } returns events
        every { userEvents.connected } returns connected
    }

    @Test
    fun `initial load exposes three most recent conversations and unread count`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { conversations.conversations() } returns (1..7).map(::conversation)
            coEvery { notifications.notifications() } returns listOf(notification("one", false), notification("two", true))

            val viewModel = HomeViewModel(conversations, notifications, userEvents)
            advanceUntilIdle()

            assertFalse(viewModel.state.value.loading)
            assertEquals(
                (1..3).map { "conversation-$it" },
                viewModel.state.value.recent
                    .map { it.id },
            )
            assertEquals(1, viewModel.state.value.unreadCount)
        }

    @Test
    fun `connection and relevant user events refresh state`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { conversations.conversations() } returns listOf(conversation(1))
            coEvery { notifications.notifications() } returns emptyList()
            val viewModel = HomeViewModel(conversations, notifications, userEvents)
            advanceUntilIdle()

            connected.value = true
            events.emit(
                UserEvent(
                    family = "notification",
                    type = "notification.created",
                    sequence = 1,
                    payload = JsonObject(emptyMap()),
                    replayed = false,
                ),
            )
            advanceUntilIdle()

            assertTrue(viewModel.state.value.connected)
            coVerify(exactly = 2) { conversations.conversations() }
            coVerify(exactly = 2) { notifications.notifications() }
        }

    @Test
    fun `completed hydration preserves a connection established while requests were in flight`() =
        runTest(mainDispatcherRule.dispatcher) {
            val conversationResult = CompletableDeferred<List<ConversationSummary>>()
            val notificationResult = CompletableDeferred<List<NotificationItem>>()
            coEvery { conversations.conversations() } coAnswers { conversationResult.await() }
            coEvery { notifications.notifications() } coAnswers { notificationResult.await() }

            val viewModel = HomeViewModel(conversations, notifications, userEvents)
            runCurrent()
            connected.value = true
            runCurrent()

            conversationResult.complete(listOf(conversation(1)))
            notificationResult.complete(emptyList())
            advanceUntilIdle()

            assertTrue(viewModel.state.value.connected)
            assertFalse(viewModel.state.value.loading)
        }

    @Test
    fun `repository failures produce a completed empty state`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { conversations.conversations() } throws IllegalStateException("offline")
            coEvery { notifications.notifications() } throws IllegalStateException("offline")

            val viewModel = HomeViewModel(conversations, notifications, userEvents)
            advanceUntilIdle()

            assertFalse(viewModel.state.value.loading)
            assertTrue(
                viewModel.state.value.recent
                    .isEmpty(),
            )
            assertEquals(0, viewModel.state.value.unreadCount)
        }

    private fun conversation(index: Int) =
        ConversationSummary(
            id = "conversation-$index",
            title = "Conversation $index",
            model = "model",
            createdAt = null,
            lastActivityAt = null,
            hasUnread = false,
            latestMessageSequence = null,
            lastReadMessageSequence = null,
            instructions = null,
            assistantId = null,
        )

    private fun notification(
        id: String,
        read: Boolean,
    ) = NotificationItem(
        id = id,
        title = id,
        preview = "preview",
        body = null,
        read = read,
        archived = false,
        priority = "normal",
        createdAt = null,
        href = null,
    )
}
