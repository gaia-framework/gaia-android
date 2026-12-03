package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationRenameCoordinatorTest {
    private val repository = mockk<ConversationRepository>()

    @Test fun `pending rename is single flight and preserves the current composer`() =
        runTest {
            val response = CompletableDeferred<Unit>()
            coEvery { repository.rename("owned", "New title") } coAnswers { response.await() }
            val state = MutableStateFlow(ChatsUiState(draft = "Retained draft", rename = ConversationRenameState("owned", "  New title  ")))
            val coordinator = ConversationRenameCoordinator(repository)
            var invalidations = 0
            coordinator.rename(this, state) { invalidations++ }
            coordinator.rename(this, state) { invalidations++ }
            runCurrent()
            coVerify(exactly = 1) { repository.rename(any(), any()) }
            response.complete(Unit)
            runCurrent()
            assertNull(state.value.rename)
            assertEquals("Retained draft", state.value.draft)
            assertEquals(1, invalidations)
        }

    @Test fun `ambiguous failure retains the title and requires explicit retry`() =
        runTest {
            coEvery { repository.rename(any(), any()) } throws IOException("unconfirmed")
            val state = MutableStateFlow(ChatsUiState(rename = ConversationRenameState("owned", "Edited title")))
            ConversationRenameCoordinator(repository).rename(this, state) {}
            runCurrent()
            assertEquals("Edited title", state.value.rename?.title)
            assertFalse(state.value.rename!!.busy)
            assertFalse(
                state.value.rename!!
                    .error
                    .isNullOrBlank(),
            )
            coVerify(exactly = 1) { repository.rename(any(), any()) }
        }
}
