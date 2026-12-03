package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ImageCatalog
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatImageDiscoveryTest {
    @Test fun `uses a supported model for a new chat without changing an existing chat model`() =
        runTest {
            val available = CatalogModel("azure/model", "Available model", "chat")
            val repository = mockk<ImageCatalogRepository>()
            coEvery { repository.discover() } returns ImageCatalog(chatModels = listOf(available))
            val draft = MutableStateFlow(ChatsUiState(selectedModel = "unavailable/model"))
            val existing = MutableStateFlow(ChatsUiState(selectedConversationId = "chat", selectedModel = "previous/model"))

            ChatImageDiscovery().refresh(this, repository, draft)
            ChatImageDiscovery().refresh(this, repository, existing)
            runCurrent()

            assertEquals(available.id, draft.value.selectedModel)
            assertEquals("previous/model", existing.value.selectedModel)
        }

    @Test fun `late failed discovery cannot overwrite a successful retry even when provider ignores cancellation`() =
        runTest {
            val first = CompletableDeferred<ImageCatalog>()
            val repository = mockk<ImageCatalogRepository>()
            var calls = 0
            coEvery { repository.discover() } coAnswers {
                if (calls++ == 0) withContext(NonCancellable) { first.await() } else ImageCatalog(discoveryFailed = false)
            }
            val state = MutableStateFlow(ChatsUiState())
            val discovery = ChatImageDiscovery()
            discovery.refresh(this, repository, state)
            runCurrent()
            discovery.refresh(this, repository, state)
            runCurrent()
            assertFalse(state.value.imageCatalog.discoveryFailed)
            first.complete(ImageCatalog(discoveryFailed = true))
            runCurrent()
            assertFalse(state.value.imageCatalog.discoveryFailed)
        }

    @Test fun `latest real discovery failure remains visible`() =
        runTest {
            val repository = mockk<ImageCatalogRepository>()
            coEvery { repository.discover() } throws IllegalStateException("unavailable")
            val state = MutableStateFlow(ChatsUiState(imageCatalog = ImageCatalog(discoveryFailed = false)))
            ChatImageDiscovery().refresh(this, repository, state)
            runCurrent()
            assertTrue(state.value.imageCatalog.discoveryFailed)
        }
}
