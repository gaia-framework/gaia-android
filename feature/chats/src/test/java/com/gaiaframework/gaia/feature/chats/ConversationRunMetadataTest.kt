package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationRunMetadataTest {
    private val repository = mockk<RunRepository>()
    private val active = Run("active", "chat", RunStatus.RUNNING)
    private val completed = Run("done", "chat", RunStatus.COMPLETED)

    @Test fun `history hydrates once and only active IDs refresh until terminal`() =
        runTest {
            coEvery { repository.conversationRuns("chat") } returns listOf(active, completed)
            coEvery { repository.run("active") } returns active andThen active.copy(status = RunStatus.COMPLETED)
            val state = MutableStateFlow(ChatsUiState(selectedConversationId = "chat"))
            val metadata = ConversationRunMetadata(repository, state)
            metadata.start(backgroundScope)
            metadata.show("chat")
            runCurrent()
            coVerify(exactly = 1) { repository.run("active") }
            advanceTimeBy(2000)
            runCurrent()
            advanceTimeBy(60_000)
            runCurrent()
            coVerify(exactly = 1) { repository.conversationRuns("chat") }
            coVerify(exactly = 2) { repository.run("active") }
            coVerify(exactly = 0) { repository.run("done") }
            assertEquals(2, state.value.runs.size)
        }

    @Test fun `metadata failure retries are bounded and preserve chat controls`() =
        runTest {
            coEvery { repository.conversationRuns("chat") } returns listOf(active)
            coEvery { repository.run("active") } throws IllegalStateException("offline")
            val original =
                ChatsUiState(selectedConversationId = "chat", activeRunId = "active", isSending = true, errorMessage = "Retained")
            val state = MutableStateFlow(original)
            val metadata = ConversationRunMetadata(repository, state)
            metadata.start(backgroundScope)
            metadata.show("chat")
            runCurrent()
            advanceTimeBy(120_000)
            runCurrent()
            coVerify(exactly = 4) { repository.run("active") }
            assertEquals("Retained", state.value.errorMessage)
            assertTrue(state.value.isSending)
            assertEquals("active", state.value.activeRunId)
        }

    @Test fun `backgrounding cancels in-flight request and resume retains terminal history`() =
        runTest {
            val blocked = CompletableDeferred<Run>()
            var cancelled = false
            coEvery { repository.conversationRuns("chat") } returns listOf(active, completed)
            coEvery { repository.run("active") } coAnswers {
                try {
                    blocked.await()
                } finally {
                    cancelled = true
                }
            }
            val state = MutableStateFlow(ChatsUiState(selectedConversationId = "chat"))
            val metadata = ConversationRunMetadata(repository, state)
            metadata.start(backgroundScope)
            metadata.show("chat")
            runCurrent()
            metadata.show(null)
            runCurrent()
            assertTrue(cancelled)
            advanceTimeBy(60_000)
            runCurrent()
            coVerify(exactly = 1) { repository.run("active") }
            assertNull(state.value.errorMessage)
            coEvery { repository.run("active") } returns active.copy(status = RunStatus.CANCELLED)
            metadata.show("chat")
            runCurrent()
            assertEquals(
                setOf("active", "done"),
                state.value.runs
                    .map { it.id }
                    .toSet(),
            )
            coVerify(exactly = 1) { repository.conversationRuns("chat") }
        }

    @Test fun `foreign metadata is ignored and cannot attach to another conversation`() =
        runTest {
            coEvery { repository.conversationRuns("chat") } returns listOf(completed.copy(conversationId = "foreign"))
            val state = MutableStateFlow(ChatsUiState(selectedConversationId = "chat"))
            val metadata = ConversationRunMetadata(repository, state)
            metadata.start(backgroundScope)
            metadata.show("chat")
            runCurrent()
            assertTrue(state.value.runs.isEmpty())
            coVerify(exactly = 0) { repository.run(any()) }
        }
}
