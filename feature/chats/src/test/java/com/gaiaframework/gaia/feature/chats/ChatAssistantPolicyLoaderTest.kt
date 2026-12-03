package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatAssistantPolicyLoaderTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val repository = mockk<AssistantRepository>()
    private val assistant = Assistant("assistant", "Assistant", null, "model", "Instructions")

    @Test
    fun `a retained old list does not decide fresh inherited policy`() =
        runTest(dispatcher.dispatcher) {
            val pending = CompletableDeferred<Assistant>()
            coEvery { repository.assistant("assistant") } coAnswers { pending.await() }
            val state = MutableStateFlow(ChatsUiState(assistants = listOf(assistant), selectedAssistantId = "assistant"))
            ChatAssistantPolicyLoader(repository).load(this, state, "assistant")
            runCurrent()
            assertTrue(state.value.assistantPolicyLoading)
            assertTrue(state.value.runWriteBlocked)
            assertEquals(null, state.value.delegationEnabled)
            pending.complete(assistant.copy(delegationEnabled = true))
            runCurrent()
            assertEquals(true, state.value.assistantDelegationEnabled)
            assertEquals(null, state.value.delegationEnabled)
            assertFalse(state.value.runWriteBlocked)
        }

    @Test
    fun `failed policy resolution remains visibly blocked until retry succeeds`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.assistant("assistant") } throws IllegalStateException("offline")
            val state = MutableStateFlow(ChatsUiState(selectedAssistantId = "assistant"))
            val loader = ChatAssistantPolicyLoader(repository)
            loader.load(this, state, "assistant")
            runCurrent()
            assertTrue(state.value.runWriteBlocked)
            assertFalse(state.value.assistantPolicyLoading)
            assertNotNull(state.value.errorMessage)
            coEvery { repository.assistant("assistant") } returns assistant
            loader.load(this, state, "assistant")
            runCurrent()
            assertFalse(state.value.runWriteBlocked)
            assertEquals(false, state.value.assistantDelegationEnabled)
        }

    @Test
    fun `explicit opt out survives inherited resolution`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.assistant("assistant") } returns assistant.copy(delegationEnabled = true)
            val state = MutableStateFlow(ChatsUiState(selectedAssistantId = "assistant", delegationEnabled = false))
            ChatAssistantPolicyLoader(repository).load(this, state, "assistant")
            runCurrent()
            assertEquals(true, state.value.assistantDelegationEnabled)
            assertEquals(false, state.value.delegationEnabled)
        }

    @Test
    fun `late selected assistant read cannot replace a new selection or a saved chat`() =
        runTest(dispatcher.dispatcher) {
            val pending = CompletableDeferred<Assistant>()
            coEvery { repository.assistant("assistant") } coAnswers { pending.await() }
            coEvery { repository.assistant("new") } returns assistant.copy(id = "new", delegationEnabled = true)
            val state = MutableStateFlow(ChatsUiState(selectedAssistantId = "assistant"))
            val loader = ChatAssistantPolicyLoader(repository)
            loader.load(this, state, "assistant")
            runCurrent()
            state.value = state.value.copy(selectedAssistantId = "new")
            loader.load(this, state, "new")
            runCurrent()
            state.value = state.value.copy(selectedConversationId = "saved", delegationEnabled = false)
            pending.complete(assistant)
            runCurrent()
            assertEquals("new", state.value.selectedAssistantId)
            assertEquals(false, state.value.delegationEnabled)
            assertEquals(true, state.value.assistantDelegationEnabled)
        }

    @Test
    fun `wrong assistant identity cannot resolve inheritance`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.assistant("assistant") } returns assistant.copy(id = "other")
            val state = MutableStateFlow(ChatsUiState(selectedAssistantId = "assistant"))
            ChatAssistantPolicyLoader(repository).load(this, state, "assistant")
            runCurrent()
            assertTrue(state.value.runWriteBlocked)
            assertEquals(null, state.value.assistantDelegationEnabled)
            assertNotNull(state.value.errorMessage)
        }
}
