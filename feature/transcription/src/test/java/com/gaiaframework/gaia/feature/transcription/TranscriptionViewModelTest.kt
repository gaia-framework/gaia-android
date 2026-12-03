package com.gaiaframework.gaia.feature.transcription

import com.gaiaframework.gaia.core.domain.features.LiveTranscriptionFactory
import com.gaiaframework.gaia.core.domain.features.TranscriptionAudioInput
import com.gaiaframework.gaia.core.domain.features.TranscriptionRepository
import com.gaiaframework.gaia.core.model.TranscriptionAudio
import com.gaiaframework.gaia.core.model.TranscriptionCapabilities
import com.gaiaframework.gaia.core.model.TranscriptionLimits
import com.gaiaframework.gaia.core.model.TranscriptionModel
import com.gaiaframework.gaia.core.model.TranscriptionOptions
import com.gaiaframework.gaia.core.model.TranscriptionResult
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class TranscriptionViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val repo = mockk<TranscriptionRepository>()
    private val audio = mockk<TranscriptionAudioInput>(relaxed = true)
    private val factory = mockk<LiveTranscriptionFactory>()
    private val model =
        TranscriptionModel("fixture/model", "Fixture", listOf("file", "file-stream"), listOf("timestamps"), listOf("wav"), 100L)
    private val file = TranscriptionAudio("audio.wav", "audio/wav", byteArrayOf(1, 2))

    @Test fun `file request is single flight and finalization replaces provisional state`() =
        runTest(main.dispatcher) {
            val vm = initialized()
            every { repo.transcribe(file, any(), true) } returns flow { emit(TranscriptionResult("Final")) }
            vm.onAction(TranscriptionAction.Start)
            vm.onAction(TranscriptionAction.Start)
            assertTrue(vm.state.value.busy)
            advanceUntilIdle()
            assertEquals("Final", vm.state.value.result.text)
            assertEquals(TranscriptPhase.Completed, vm.state.value.phase)
            assertFalse(vm.state.value.provisional)
            verify(exactly = 1) { repo.transcribe(file, any(), true) }
        }

    @Test fun `failed stream and cancellation preserve received text and release input`() =
        runTest(main.dispatcher) {
            val vm = initialized()
            every { repo.transcribe(file, any(), true) } returns
                flow {
                    emit(TranscriptionResult("Keep me"))
                    throw IOException("offline")
                }
            vm.onAction(TranscriptionAction.Start)
            advanceUntilIdle()
            assertEquals(TranscriptPhase.Incomplete, vm.state.value.phase)
            assertEquals("Keep me", vm.state.value.result.text)
            every { repo.transcribe(file, any(), true) } returns
                flow {
                    emit(TranscriptionResult("Partial"))
                    awaitCancellation()
                }
            vm.onAction(TranscriptionAction.Start)
            runCurrent()
            vm.onAction(TranscriptionAction.Cancel)
            advanceUntilIdle()
            assertFalse(vm.state.value.busy)
            assertEquals("Partial", vm.state.value.result.text)
            verify(atLeast = 1) { audio.stop() }
        }

    @Test fun `unsupported options are omitted and switching model clears incompatible options`() =
        runTest(main.dispatcher) {
            val vm = initialized()
            vm.onAction(
                TranscriptionAction.Edit(
                    vm.state.value.form
                        .copy(prompt = "private", keywords = "GAIA", timestamps = true),
                ),
            )
            assertEquals(TranscriptionOptions(model.id, timestamps = true), vm.state.value.options())
            vm.onAction(
                TranscriptionAction.Edit(
                    vm.state.value.form
                        .copy(live = true),
                ),
            )
            assertEquals("", vm.state.value.form.prompt)
            assertFalse(vm.state.value.form.timestamps)
        }

    private suspend fun initialized(): TranscriptionViewModel {
        coEvery { repo.capabilities() } returns
            TranscriptionCapabilities(listOf(model), model.id, null, TranscriptionLimits(60_000, 10_000, 5_000, 4_800))
        coEvery { audio.importAudio("fixture", 100L) } returns file
        val vm = TranscriptionViewModel(repo, audio, factory)
        main.dispatcher.scheduler.advanceUntilIdle()
        vm.onAction(TranscriptionAction.Import("fixture"))
        main.dispatcher.scheduler.advanceUntilIdle()
        return vm
    }

    @Test fun `voice note stops exactly at its one minute memory bound`() =
        runTest(main.dispatcher) {
            val vm = initialized()
            every { audio.microphone() } returns flow { repeat(61) { emit(ByteArray(48_000)) } }
            vm.onAction(TranscriptionAction.Record)
            advanceUntilIdle()
            assertEquals(
                60.0,
                vm.state.value.audio
                    ?.durationSeconds,
            )
            assertEquals(
                60 * 48_000 + 44,
                vm.state.value.audio
                    ?.byteCount,
            )
            assertEquals(TranscriptPhase.Idle, vm.state.value.phase)
            verify(atLeast = 1) { audio.stop() }
        }
}
