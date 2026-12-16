package com.gaiaframework.gaia.feature.media

import com.gaiaframework.gaia.core.domain.features.MediaCreationRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.ChatUploadProgress
import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.GenerationCapabilities
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.MediaPage
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MusicCreationTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<MediaRepository>()
    private val creator = mockk<MediaCreationRepository>()
    private val model =
        GenerationModel(
            "fixture/music",
            capabilities =
                GenerationCapabilities(
                    formats = listOf("mp3"),
                    audioReference = true,
                    editing = true,
                    maxReferenceBytes = 5_000_000L,
                    uploadPartBytes = 1_000_000,
                ),
        )
    private val song =
        MediaItem(
            "song",
            "Dawn.mp3",
            "audio",
            null,
            null,
            status = "ready",
            mimeType = "audio/mpeg",
            music = true,
            editable = true,
            generationModel = model.id,
        )

    init {
        coEvery { creator.models(any()) } returns emptyList()
        coEvery { creator.models("music") } returns listOf(model)
        coEvery { repository.mediaPage(type = "audio") } returns MediaPage(listOf(song))
    }

    @Test
    fun olderServersKeepTheirImageAndVideoActions() =
        runTest {
            coEvery { creator.models("music") } throws GaiaServiceException(404, null, "Music catalog unavailable")
            coEvery { creator.models("image") } returns listOf(GenerationModel("image"))
            coEvery { creator.models("video") } returns listOf(GenerationModel("video"))

            val vm = MediaCreationViewModel(creator, repository)
            advanceUntilIdle()
            vm.open("music")
            assertNull(vm.state.value.kind)
            assertEquals(setOf("image", "video"), vm.state.value.catalogs.keys)
            assertTrue(
                vm.state.value.catalogFailures
                    .isEmpty(),
            )
        }

    @Test
    fun retryAfterAudioListFailureKeepsDraftAndDoesNotReportAnEmptyLibrary() =
        runTest {
            coEvery { repository.mediaPage(type = "audio") } throws IllegalStateException() andThen MediaPage(listOf(song))
            val vm = MediaCreationViewModel(creator, repository)
            advanceUntilIdle()
            vm.open("music")
            advanceUntilIdle()
            vm.change(GenerationDraft(model, mode = "reference", prompt = "Dawn"))
            assertTrue(vm.state.value.libraryFailed)
            assertFalse(vm.state.value.loadingLibrary)

            vm.loadLibrary()
            advanceUntilIdle()
            assertEquals(
                "Dawn",
                vm.state.value.draft
                    ?.prompt,
            )
            assertEquals(listOf(song), vm.state.value.library)
            assertFalse(vm.state.value.libraryFailed)
        }

    @Test
    fun dismissingWhileGeneratingKeepsOneRequestAndLetsServerNotify() =
        runTest {
            val pending = CompletableDeferred<List<MediaItem>>()
            coEvery { creator.generate("music", any()) } coAnswers { pending.await() }
            val vm = MediaCreationViewModel(creator, repository)
            advanceUntilIdle()
            vm.open("music")
            vm.change(GenerationDraft(model, prompt = "Dawn"))
            vm.generate()
            vm.generate()
            runCurrent()
            vm.closeComposer()
            assertTrue(vm.state.value.busy)
            pending.complete(listOf(song))
            advanceUntilIdle()
            assertFalse(vm.state.value.busy)
            assertNull(vm.state.value.draft)
            assertNull(vm.state.value.result)
            assertEquals(1L, vm.state.value.revision)
            coVerify(exactly = 1) { creator.generate("music", any()) }
            coVerify(exactly = 0) { creator.notifyVideo(any(), any()) }
        }

    @Test
    fun uploadingAnInstrumentalBindsTheReceiptAndNeverSendsTheLocalFileToGeneration() =
        runTest {
            val source = ChatUploadSource("Piano.mp3", 5000, "audio/mpeg", 6_000_000) { error("Unused in this fixture") }
            val reference = song.copy(id = "upload", music = false, editable = false, generationModel = null)
            coEvery { creator.uploadAudio(source, 5_000_000, 1_000_000, any()) } returns reference
            val vm = MediaCreationViewModel(creator, repository)
            advanceUntilIdle()
            vm.open("music")
            vm.change(GenerationDraft(model, mode = "reference", prompt = "Dawn"))
            vm.uploadInstrumental { source }
            assertTrue(vm.state.value.savingUploads)
            vm.generate()

            val state = vm.state.first { !it.savingUploads }
            val request = checkNotNull(state.draft?.request("music"))
            assertEquals("upload", request.referenceMediaId)
            assertNull(request.editMediaId)
            assertEquals(reference, state.library.first())
            coVerify(exactly = 0) { creator.generate(any(), any()) }
        }

    @Test
    fun uploadProgressSkipsUnknownSizesAndIgnoresStaleCallbacks() {
        val upload = CreationState(kind = "music", savingUploads = true)
        assertNull(upload.withMusicProgress(ChatUploadProgress(5, null, true)).audioProgress)
        val halfway = ChatUploadProgress(5, 10, false)
        assertEquals(0.5f, upload.withMusicProgress(halfway).audioProgress)
        val closed = upload.copy(savingUploads = false, message = "Saved")
        assertEquals(closed, closed.withMusicProgress(halfway))
    }
}
