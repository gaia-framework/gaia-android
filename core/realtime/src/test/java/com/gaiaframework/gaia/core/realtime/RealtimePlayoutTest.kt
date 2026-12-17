package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.realtime.live.LivePlaybackPosition
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RealtimePlayoutTest {
    private val receipts = mutableListOf<String>()
    private val waiting = event("""{"continuationId":"ticket","responseId":"one","playbackCancellation":true}""")
    private val first = event("""{"type":"response.output_audio.delta","response_id":"one"}""")
    private var position = LivePlaybackPosition(100, 24_000, 0)
    private var clears = 0

    @Test fun silentToolResponsesCanProceedButAnInterruptedWaitCannotRestartPlayback() =
        runTest {
            position = LivePlaybackPosition(0, 0, 0)
            val gate = RealtimePlayout(this, { position }, { clears++ })
            gate.await(waiting, receipts::add)
            assertTrue(receipts.single().contains("playback_completed"))
            gate.reset()
            gate.interrupt()
            gate.await(waiting, receipts::add)
            assertTrue(receipts.last().contains("playback_cancelled"))
            assertEquals(2, receipts.size)
        }

    @Test fun toolOnlyTurnWaitsForEarlierAudioToDrain() =
        runTest {
            val gate = RealtimePlayout(this, { position }, { clears++ }) { testScheduler.currentTime }
            gate.startToolTurnDuringPlayback()
            val toolWait = event("""{"continuationId":"tool","playbackCancellation":true}""")
            gate.await(toolWait, receipts::add)
            advanceTimeBy(100)
            assertTrue(receipts.isEmpty())
            position = LivePlaybackPosition(24_100, 0, 0)
            advanceUntilIdle()
            gate.await(toolWait, receipts::add)
            assertTrue(receipts.single().contains("playback_completed"))
            assertEquals(0, clears)
        }

    @Test fun interruptedOrDiscardedPlaybackCannotCompleteTheFollowingToolTurn() =
        runTest {
            val gate = RealtimePlayout(this, { position }, { clears++ }) { testScheduler.currentTime }
            val toolWait = event("""{"continuationId":"tool","responseId":"two","playbackCancellation":true}""")
            gate.startToolTurnDuringPlayback()
            gate.await(toolWait, receipts::add)
            gate.interrupt()
            advanceUntilIdle()
            assertTrue(receipts.single().contains("playback_cancelled"))
            gate.reset()
            gate.startToolTurnDuringPlayback()
            gate.await(toolWait, receipts::add)
            position = LivePlaybackPosition(100, 0, 24_000)
            advanceUntilIdle()
            assertEquals(2, receipts.size)
            assertTrue(receipts.last().contains("playback_cancelled"))
        }

    private fun RealtimePlayout.startToolTurnDuringPlayback() {
        assertTrue(admit(first))
        assertTrue(audio { true })
        admit(event("""{"type":"response.done","response":{"id":"one","status":"completed"}}"""))
        assertTrue(admit(event("""{"type":"response.created","response":{"id":"two"}}""")))
    }

    @Test fun onlyActualDeviceDrainCompletesOnce() =
        runTest {
            val gate = RealtimePlayout(this, { position }, { clears++ }) { testScheduler.currentTime }
            assertTrue(gate.admit(first))
            gate.audio { true }
            gate.await(waiting, receipts::add)
            gate.await(waiting, receipts::add)
            advanceTimeBy(2_500)
            assertTrue(receipts.isEmpty())
            position = LivePlaybackPosition(24_100, 0, 0)
            advanceUntilIdle()
            gate.await(waiting, receipts::add)
            advanceUntilIdle()
            assertTrue(receipts.single().contains("playback_completed"))
            assertEquals(0, clears)
        }

    @Test fun interruptFencesDelayedAudioTranscriptAndDuplicateCompletions() =
        runTest {
            val gate = RealtimePlayout(this, { position }, { clears++ }) { testScheduler.currentTime }
            gate.admit(first)
            gate.audio { true }
            gate.await(waiting, receipts::add)
            advanceTimeBy(500)
            gate.admit(event("""{"type":"input_audio_buffer.speech_started"}"""))
            assertEquals(1, clears)
            assertFalse(gate.admit(first))
            assertTrue(gate.admit(event("""{"type":"response.created","response":{"id":"two"}}""")))
            assertFalse(gate.admit(event("""{"type":"response.output_audio_transcript.delta","response_id":"one"}""")))
            gate.await(waiting, receipts::add)
            position = LivePlaybackPosition(24_100, 0, 0)
            advanceUntilIdle()
            assertTrue(receipts.single().contains("playback_cancelled"))
        }

    @Test fun anonymousTailOfAnInterruptedIdentifiedResponseWaitsForANewTurn() =
        runTest {
            val gate = RealtimePlayout(this, { position }, { clears++ })
            val anonymous = event("""{"type":"response.output_audio.delta"}""")
            gate.admit(first)
            gate.audio { true }
            gate.interrupt()
            assertFalse(gate.acceptsAnonymousAudio())
            assertFalse(gate.admit(anonymous))
            assertFalse(gate.admit(event("""{"type":"response.output_audio_transcript.delta"}""")))
            assertTrue(gate.admit(event("""{"type":"response.created"}""")))
            assertTrue(gate.acceptsAnonymousAudio())
            assertTrue(gate.admit(anonymous))
            assertFalse(gate.admit(first))
            gate.admit(event("""{"type":"response.done","response":{"id":"cancelled","status":"cancelled"}}"""))
            assertFalse(gate.admit(event("""{"type":"response.output_audio.delta","response_id":"cancelled"}""")))
            assertEquals(1, clears)
        }

    @Test fun anonymousOnlyProvidersCanContinueAfterAnInterruptionWithoutAResponseCreated() =
        runTest {
            val gate = RealtimePlayout(this, { position }, { clears++ })
            val anonymous = event("""{"type":"response.output_audio.delta"}""")
            assertTrue(gate.admit(anonymous))
            gate.audio { true }
            gate.interrupt()
            assertTrue(gate.acceptsAnonymousAudio())
            assertTrue(gate.admit(anonymous))
            gate.audio { true }
            gate.await(event("""{"continuationId":"legacy"}"""), receipts::add)
            position = LivePlaybackPosition(24_100, 0, 0)
            advanceUntilIdle()
            assertTrue(receipts.single().contains("playback_completed"))
        }

    @Test fun timeoutsCancellationCapabilityAndConnectionReplacementNeverSignalCompletion() =
        runTest {
            val gate = RealtimePlayout(this, { position }, { clears++ }) { testScheduler.currentTime }
            gate.admit(first)
            gate.audio { true }
            gate.await(waiting, receipts::add)
            advanceUntilIdle()
            assertTrue(receipts.single().contains("playback_cancelled"))
            gate.reset()
            gate.admit(first)
            gate.audio { true }
            gate.await(event("""{"continuationId":"legacy"}"""), receipts::add)
            gate.interrupt()
            gate.reset()
            gate.admit(first)
            gate.audio { true }
            gate.await(waiting, receipts::add)
            gate.reset()
            advanceUntilIdle()
            assertEquals(1, receipts.size)
        }

    private fun event(value: String) = Json.parseToJsonElement(value).jsonObject
}
