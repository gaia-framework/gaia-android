package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.features.GoogleIntegrationRepository
import com.gaiaframework.gaia.core.model.MediaExport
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GoogleDownloadsViewModelTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val repository = mockk<GoogleIntegrationRepository>()
    private val id = "a".repeat(32)
    private val path = "/integrations/google/downloads/$id"
    private val export = MediaExport("content://private/file", "report.txt", "text/plain")

    @Test fun `signed out launch cleans exports once and owner changes cannot claim stale exports`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.clearDownloads() } returns Unit
            coEvery { repository.download(id) } returns export
            val model = GoogleDownloadsViewModel(repository, mockk(relaxed = true))
            model.session(null)
            model.session(null)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.clearDownloads() }
            model.session(1)
            model.download(path)
            advanceUntilIdle()
            assertNull(model.takeExport(2))
            model.session(2)
            assertNull(model.takeExport(2))
            model.download(path)
            advanceUntilIdle()
            assertEquals(export, model.takeExport(2))
            assertNull(model.takeExport(2))
        }

    @Test fun `only exact links in an authenticated session reach the private downloader`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.clearDownloads() } returns Unit
            coEvery { repository.download(id) } returns export
            val model = GoogleDownloadsViewModel(repository, mockk(relaxed = true))
            model.download(path)
            model.session(1)
            advanceUntilIdle()
            model.download("https://other.example$path")
            advanceUntilIdle()
            coVerify(exactly = 0) { repository.download(any()) }
            model.download(path)
            advanceUntilIdle()
            assertEquals(export, model.state.value.export)
            coVerify(exactly = 1) { repository.download(id) }
        }

    @Test fun `cancellation and owner changes suppress late export completion`() =
        runTest(dispatcher.dispatcher) {
            for (changeOwner in listOf(false, true)) {
                coEvery { repository.clearDownloads() } returns Unit
                val pending = CompletableDeferred<MediaExport>()
                coEvery { repository.download(id) } coAnswers { withContext(NonCancellable) { pending.await() } }
                val model = GoogleDownloadsViewModel(repository, mockk(relaxed = true))
                model.session(1)
                advanceUntilIdle()
                model.download(path)
                runCurrent()
                if (changeOwner) model.session(2) else model.cancel()
                pending.complete(export)
                advanceUntilIdle()
                assertNull(model.state.value.export)
                if (!changeOwner) assertEquals("Integration download cancelled.", model.state.value.error)
            }
        }

    @Test fun `expired download and share launch failures have visible retry guidance`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.clearDownloads() } returns Unit
            coEvery { repository.download(id) } throws IllegalStateException("private server details")
            val model = GoogleDownloadsViewModel(repository, mockk(relaxed = true))
            model.session(1)
            advanceUntilIdle()
            model.download(path)
            advanceUntilIdle()
            assertNotNull(model.state.value.error)
            assertNull(model.state.value.export)
            model.exportNotice("Could not open Share. Download the file again and retry.")
            assertEquals("Could not open Share. Download the file again and retry.", model.state.value.error)
        }

    @Test fun `file ready stays owner bound until an explicit save share or cancel claim`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.clearDownloads() } returns Unit
            coEvery { repository.download(id) } returns export
            val model = GoogleDownloadsViewModel(repository, mockk(relaxed = true))
            model.session(1)
            advanceUntilIdle()
            model.download(path)
            advanceUntilIdle()
            assertEquals(export, model.state.value.export)
            assertEquals(false, model.ownsSession(null))
            assertEquals(false, model.ownsSession(2))
            assertNull(model.takeExport(2))
            assertEquals(export, model.takeExport(1))
            assertNull(model.takeExport(1))
            model.exportNotice("File save cancelled.")
            assertNull(model.state.value.export)
            model.session(2)
            assertEquals(false, model.ownsSession(1))
            assertNull(model.state.value.error)
            model.download(path)
            advanceUntilIdle()
            assertEquals(export, model.state.value.export)
        }
}
