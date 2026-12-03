package com.gaiaframework.gaia.feature.transcription

import com.gaiaframework.gaia.core.domain.features.LiveTranscriptionConnection
import com.gaiaframework.gaia.core.domain.features.LiveTranscriptionFactory
import com.gaiaframework.gaia.core.domain.features.TranscriptionAudioInput
import com.gaiaframework.gaia.core.model.LiveTranscriptEvent
import com.gaiaframework.gaia.core.model.TranscriptionCapabilities
import com.gaiaframework.gaia.core.model.TranscriptionLimits
import com.gaiaframework.gaia.core.model.TranscriptionModel
import com.gaiaframework.gaia.core.model.TranscriptionOptions
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TranscriptionLiveSessionTest {
    @Test fun `stop drains accepted sends before finalizing and closes resources`() =
        runTest {
            val input = mockk<TranscriptionAudioInput>()
            val captureStopped = CompletableDeferred<Unit>()
            every { input.stop() } answers {
                captureStopped.complete(Unit)
                Unit
            }
            every { input.microphone() } returns
                flow {
                    emit(byteArrayOf(1, 2, 3, 4, 5, 6))
                    captureStopped.await()
                }
            val socket = FixtureConnection()
            val factory = mockk<LiveTranscriptionFactory>()
            coEvery { factory.connect(any<CoroutineScope>()) } returns socket
            val session = TranscriptionLiveSession(factory, input)
            var state = initial()
            val job = launch { session.run(state) { state = it(state) } }
            runCurrent()
            assertTrue(socket.sending)
            session.stop()
            runCurrent()
            assertEquals(0, socket.finalized)
            socket.release.complete(Unit)
            advanceUntilIdle()
            job.join()
            assertEquals(listOf(4, 2), socket.frameSizes)
            assertEquals(1, socket.finalized)
            assertEquals(TranscriptPhase.Completed, state.phase)
            assertEquals("Final transcript", state.result.text)
            assertFalse(state.provisional)
            assertTrue(socket.closed)
        }

    @Test fun `provider incomplete stop retains text and never reports completed`() =
        runTest {
            val input = mockk<TranscriptionAudioInput>(relaxed = true)
            every { input.microphone() } returns flow { emit(byteArrayOf(1, 2)) }
            val socket = FixtureConnection(complete = false)
            socket.release.complete(Unit)
            val factory = mockk<LiveTranscriptionFactory>()
            coEvery { factory.connect(any<CoroutineScope>()) } returns socket
            var state = initial()
            TranscriptionLiveSession(factory, input).run(state) { state = it(state) }
            assertEquals(TranscriptPhase.Incomplete, state.phase)
            assertEquals("Final transcript", state.result.text)
            assertTrue(socket.closed)
        }

    private fun initial(): TranscriptionUiState {
        val model = TranscriptionModel("fixture/live", "Live", listOf("live"), emptyList(), emptyList(), null)
        return TranscriptionUiState(
            capabilities = TranscriptionCapabilities(listOf(model), null, model.id, LIMITS),
            loading = false,
            form = TranscriptionForm(live = true, modelId = model.id),
        )
    }

    @Test fun `a complete stop flag cannot hide remaining provisional text`() =
        runTest {
            val input = mockk<TranscriptionAudioInput>(relaxed = true)
            every { input.microphone() } returns flow { emit(byteArrayOf(1, 2)) }
            val socket = FixtureConnection(finalTurn = false)
            socket.release.complete(Unit)
            val factory = mockk<LiveTranscriptionFactory>()
            coEvery { factory.connect(any<CoroutineScope>()) } returns socket
            var state = initial()
            TranscriptionLiveSession(factory, input).run(state) { state = it(state) }
            assertEquals(TranscriptPhase.Incomplete, state.phase)
            assertTrue(state.provisional)
            assertEquals("Final transcript", state.result.text)
        }

    private class FixtureConnection(
        private val complete: Boolean = true,
        private val finalTurn: Boolean = true,
    ) : LiveTranscriptionConnection {
        private val channel = Channel<LiveTranscriptEvent>(16)
        override val events = channel.receiveAsFlow()
        val release = CompletableDeferred<Unit>()
        var sending = false
        var finalized = 0
        var closed = false
        val frameSizes = mutableListOf<Int>()

        override suspend fun configure(options: TranscriptionOptions) {
            channel.send(LiveTranscriptEvent("transcription.configured", "session", 1, limits = LIMITS))
        }

        override suspend fun audio(bytes: ByteArray) {
            sending = true
            release.await()
            frameSizes += bytes.size
            sending = false
        }

        override fun commit() = Unit

        override fun finalizeInput() {
            finalized++
            check(!sending)
            channel.trySend(
                LiveTranscriptEvent(
                    if (finalTurn) "transcription.final" else "transcription.partial",
                    "session",
                    2,
                    "turn",
                    text = "Final transcript",
                ),
            )
            channel.trySend(LiveTranscriptEvent("transcription.stopped", "session", 3, complete = complete))
        }

        override fun cancel() = Unit

        override fun close() {
            closed = true
            channel.close()
        }
    }

    private companion object {
        val LIMITS = TranscriptionLimits(60_000, 10_000, 1_000, 4)
    }
}
