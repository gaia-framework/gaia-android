package com.gaiaframework.gaia.feature.media

import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.MediaPage
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MediaViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<MediaRepository>()

    @Test
    fun `failed media links clear old actions and retry the requested item`() =
        runTest {
            val previous = media("one")
            val target = media("two")
            coEvery { repository.mediaPage() } returns MediaPage(listOf(previous))
            coEvery { repository.media("two") } throws IllegalStateException() andThen target
            val model = MediaViewModel(repository)
            advanceUntilIdle()
            model.onAction(MediaAction.Select(previous))
            model.onAction(MediaAction.RequestDelete(previous))
            model.onAction(MediaAction.Open("two"))
            advanceUntilIdle()
            assertEquals("two", model.state.value.openingId)
            assertNull(model.state.value.selected)
            assertNull(model.state.value.pendingDelete)
            assertFalse(model.state.value.previewLoading)

            model.onAction(MediaAction.Open("two"))
            advanceUntilIdle()
            assertEquals(target, model.state.value.selected)
            assertNull(model.state.value.openingId)
            coVerify(exactly = 1) { repository.mediaPage() }
        }

    @Test
    fun `clearing filters cancels pending search and starts one unfiltered first page with existing sort and layout`() =
        runTest {
            coEvery { repository.mediaPage() } returns MediaPage(emptyList())
            coEvery { repository.mediaPage(oldestFirst = true) } returns MediaPage(listOf(media("first")), "next")
            coEvery { repository.mediaPage(type = "video", oldestFirst = true) } returns MediaPage(emptyList())
            val model = MediaViewModel(repository)
            advanceUntilIdle()
            model.onAction(MediaAction.ToggleLayout)
            model.onAction(MediaAction.Sort(true))
            advanceUntilIdle()
            model.onAction(MediaAction.Filter("video"))
            advanceUntilIdle()
            model.onAction(MediaAction.Search("private"))
            model.onAction(MediaAction.ClearFilters)
            advanceUntilIdle()

            val state = model.state.value
            assertTrue(state.query.isEmpty())
            assertNull(state.type)
            assertTrue(state.oldestFirst)
            assertFalse(state.grid)
            assertEquals(listOf("first"), state.items.map { it.id })
            assertEquals("next", state.nextCursor)
            coVerify(exactly = 2) { repository.mediaPage(oldestFirst = true) }
            coVerify(exactly = 0) { repository.mediaPage("private", "video", null, true) }
        }

    @Test fun `opening playback and fullscreen resolve current delivery metadata instead of stale list URLs`() =
        runTest {
            val stale = media("one").copy(type = "video", previewUrl = "https://old", urlExpiresAt = "2000-01-01T00:00:00Z")
            coEvery { repository.mediaPage() } returns MediaPage(listOf(stale))
            coEvery { repository.media("one") } returns stale.copy(previewUrl = "https://fresh")
            val model = MediaViewModel(repository)
            advanceUntilIdle()
            model.onAction(MediaAction.Select(stale))
            assertTrue(model.state.value.previewLoading)
            assertNull(
                model.state.value.selected
                    ?.previewUrl,
            )
            advanceUntilIdle()
            assertEquals(
                "https://fresh",
                model.state.value.selected
                    ?.previewUrl,
            )
            model.onAction(MediaAction.ToggleFullscreen)
            advanceUntilIdle()
            coVerify(exactly = 2) { repository.media("one") }
            assertTrue(model.state.value.fullscreen)
        }

    @Test fun `late playback resolution cannot reopen a dismissed selection`() =
        runTest {
            val item = media("one").copy(type = "audio", previewUrl = "https://old")
            val pending = CompletableDeferred<MediaItem>()
            coEvery { repository.mediaPage() } returns MediaPage(listOf(item))
            coEvery { repository.media("one") } coAnswers { withContext(NonCancellable) { pending.await() } }
            val model = MediaViewModel(repository)
            advanceUntilIdle()
            model.onAction(MediaAction.Select(item))
            runCurrent()
            model.onAction(MediaAction.CloseDetail)
            pending.complete(item.copy(previewUrl = "https://fresh"))
            advanceUntilIdle()
            assertNull(model.state.value.selected)
            assertFalse(model.state.value.previewLoading)
        }

    @Test fun `failed playback refresh never exposes the stale URL or private exception`() =
        runTest {
            val item = media("one").copy(type = "audio", previewUrl = "https://old")
            coEvery { repository.mediaPage() } returns MediaPage(listOf(item))
            coEvery { repository.media("one") } throws IllegalStateException("private signed URL")
            val model = MediaViewModel(repository)
            advanceUntilIdle()
            model.onAction(MediaAction.Select(item))
            advanceUntilIdle()
            assertNull(
                model.state.value.selected
                    ?.previewUrl,
            )
            assertFalse(model.state.value.previewLoading)
            assertEquals("Media preview is temporarily unavailable.", model.state.value.previewError)
        }

    @Test
    fun `local presentation state never invokes the repository`() =
        runTest(mainDispatcherRule.dispatcher) {
            val item = media("one")
            coEvery { repository.mediaPage() } returns MediaPage(listOf(item))
            val viewModel = MediaViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(MediaAction.Select(item))
            viewModel.onAction(MediaAction.ToggleLayout)
            viewModel.onAction(MediaAction.ToggleFullscreen)

            assertEquals(item, viewModel.state.value.selected)
            assertFalse(viewModel.state.value.grid)
            assertTrue(viewModel.state.value.fullscreen)
            coVerify(exactly = 1) { repository.mediaPage() }
        }

    @Test
    fun `export exposes a one shot scoped result`() =
        runTest(mainDispatcherRule.dispatcher) {
            val item = media("one")
            val export = MediaExport("content://gaia/export", "one.png", "image/png")
            coEvery { repository.mediaPage() } returns MediaPage(listOf(item))
            coEvery { repository.export("one") } returns export
            val viewModel = MediaViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(MediaAction.Export(item))
            advanceUntilIdle()
            assertEquals(export, viewModel.state.value.export)
            assertNull(viewModel.state.value.activeDownloadId)

            viewModel.onAction(MediaAction.ExportHandled)
            assertNull(viewModel.state.value.export)
        }

    @Test
    fun `confirmed deletion removes matching list and detail state`() =
        runTest(mainDispatcherRule.dispatcher) {
            val first = media("one")
            val second = media("two")
            coEvery { repository.mediaPage() } returns MediaPage(listOf(first, second))
            coEvery { repository.delete("one") } returns Unit
            val viewModel = MediaViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(MediaAction.Select(first))
            viewModel.onAction(MediaAction.RequestDelete(first))
            viewModel.onAction(MediaAction.ConfirmDelete)
            advanceUntilIdle()

            assertEquals(listOf(second), viewModel.state.value.items)
            assertNull(viewModel.state.value.selected)
            assertNull(viewModel.state.value.pendingDelete)
        }

    @Test fun `search cancels stale pages and preserves filters across pagination and retries`() =
        runTest {
            val late = CompletableDeferred<MediaPage>()
            coEvery { repository.mediaPage() } coAnswers { withContext(NonCancellable) { late.await() } }
            coEvery { repository.mediaPage("sample", "video", null) } returns MediaPage(listOf(media("a")), "next/+")
            coEvery { repository.mediaPage("sample", "video", "next/+") } throws IllegalStateException() andThen
                MediaPage(listOf(media("a"), media("b")))
            val model = MediaViewModel(repository)
            runCurrent()
            model.onAction(MediaAction.Search(" sample "))
            model.onAction(MediaAction.Filter("video"))
            late.complete(MediaPage(listOf(media("wrong"))))
            advanceUntilIdle()
            assertEquals(
                listOf("a"),
                model.state.value.items
                    .map { it.id },
            )
            model.onAction(MediaAction.LoadMore)
            model.onAction(MediaAction.LoadMore)
            advanceUntilIdle()
            assertTrue(model.state.value.pageError)
            assertEquals("next/+", model.state.value.nextCursor)
            model.onAction(MediaAction.LoadMore)
            advanceUntilIdle()
            assertEquals(
                listOf("a", "b"),
                model.state.value.items
                    .map { it.id },
            )
            assertNull(model.state.value.nextCursor)
        }

    @Test fun `changing sort discards the old cursor and pages in the new order`() =
        runTest {
            coEvery { repository.mediaPage() } returns MediaPage(listOf(media("recent")), "newest-cursor")
            coEvery { repository.mediaPage(oldestFirst = true) } returns MediaPage(listOf(media("old")), "oldest-cursor")
            coEvery { repository.mediaPage(cursor = "oldest-cursor", oldestFirst = true) } returns MediaPage(listOf(media("next")))
            val model = MediaViewModel(repository)
            advanceUntilIdle()
            model.onAction(MediaAction.Sort(oldestFirst = true))
            advanceUntilIdle()
            model.onAction(MediaAction.LoadMore)
            advanceUntilIdle()
            assertEquals(
                listOf("old", "next"),
                model.state.value.items
                    .map { it.id },
            )
            coVerify(exactly = 0) { repository.mediaPage(cursor = "newest-cursor", oldestFirst = true) }
        }

    @Test fun `remove from library never permanently deletes the media`() =
        runTest {
            val item = media("keep-file")
            coEvery { repository.mediaPage() } returns MediaPage(listOf(item))
            coEvery { repository.removeFromLibrary(item.id) } returns Unit
            val model = MediaViewModel(repository)
            advanceUntilIdle()
            model.onAction(MediaAction.RemoveFromLibrary(item))
            advanceUntilIdle()
            assertTrue(
                model.state.value.items
                    .isEmpty(),
            )
            coVerify(exactly = 0) { repository.delete(any()) }
        }

    private fun media(id: String) =
        MediaItem(
            id = id,
            name = "Media $id",
            type = "image",
            previewUrl = null,
            createdAt = null,
            status = "completed",
        )
}
