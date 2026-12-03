package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.model.VoiceCaption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeVoiceSubagentResultSpeechGateTest {
    private val expected = listOf("391", "133")

    private fun caption(
        id: String,
        text: String,
        revision: Long = 1,
        epoch: Int = 1,
        speaker: String = "assistant",
    ) = VoiceCaption(id, id, speaker, text, revision, 0, epoch)

    @Test fun greetingAndOnlyOneResultCannotQualifyFinalChildSpeech() {
        assertTrue(
            NativeVoiceSubagentResultSpeechJourney
                .matchingCaptions(
                    listOf(caption("a", "I will ask the helpers")),
                    emptyMap(),
                    expected,
                    1,
                ).isEmpty(),
        )
        assertTrue(
            NativeVoiceSubagentResultSpeechJourney
                .matchingCaptions(
                    listOf(caption("a", "The first result is 391")),
                    emptyMap(),
                    expected,
                    1,
                ).isEmpty(),
        )
    }

    @Test fun bothFreshCanonicalValuesCanSpanEntriesAndMustMatchCurrentEpoch() {
        val first = caption("a", "The first is three hundred ninety one")
        val second = caption("b", "The other is one hundred thirty three")
        assertEquals(
            listOf(first, second),
            NativeVoiceSubagentResultSpeechJourney.matchingCaptions(listOf(first, second), emptyMap(), expected, 1),
        )
        assertTrue(
            NativeVoiceSubagentResultSpeechJourney
                .matchingCaptions(
                    listOf(first.copy(epoch = 2), second),
                    emptyMap(),
                    expected,
                    1,
                ).isEmpty(),
        )
        assertTrue(
            NativeVoiceSubagentResultSpeechJourney
                .matchingCaptions(
                    listOf(first.copy(speaker = "user"), second),
                    emptyMap(),
                    expected,
                    1,
                ).isEmpty(),
        )
    }

    @Test fun oldOrUnchangedCaptionsCannotStandInForFinalResult() {
        val old = caption("a", "391 and 133")
        assertTrue(NativeVoiceSubagentResultSpeechJourney.matchingCaptions(listOf(old), mapOf(old.id to old), expected, 1).isEmpty())
        val revised = old.copy(text = old.text + ". The final results are 391 and 133", revision = 2)
        assertEquals(
            listOf(revised),
            NativeVoiceSubagentResultSpeechJourney.matchingCaptions(listOf(revised), mapOf(old.id to old), expected, 1),
        )
    }

    @Test fun splitNumberCannotLeaveItsPartialContributorsUnvalidated() {
        assertTrue(
            NativeVoiceSubagentResultSpeechJourney
                .matchingCaptions(
                    listOf(
                        caption("a", "The first result is three hundred"),
                        caption("b", "ninety one."),
                        caption("c", "The second result is one hundred thirty three."),
                    ),
                    emptyMap(),
                    expected,
                    1,
                ).isEmpty(),
        )
    }

    @Test fun acceptedIsDistinctFromSentAndEpochOrUnknownStateFails() {
        for (state in listOf("pending", "sent", "accepted", "uncertain")) {
            assertEquals(state, NativeVoiceSubagentResultSpeechJourney.observedState(JSONObject().put("state", state).put("epoch", 1), 1))
        }
        assertTrue(
            runCatching {
                NativeVoiceSubagentResultSpeechJourney.observedState(JSONObject().put("state", "accepted").put("epoch", 2), 1)
            }.isFailure,
        )
        assertTrue(
            runCatching {
                NativeVoiceSubagentResultSpeechJourney.observedState(JSONObject().put("state", "unknown").put("epoch", 1), 1)
            }.isFailure,
        )
    }

    @Test fun timedGroupingPreservesPartialWithoutInventingProviderTurnFinality() {
        val entry = JSONObject().put("partial", false).put("startMs", 100).put("endMs", 200)
        assertTrue(NativeVoiceSubagentResultSpeechJourney.validTimedEntry(entry))
        assertTrue(NativeVoiceSubagentResultSpeechJourney.validTimedEntry(entry.put("partial", true)))
        entry.remove("partial")
        assertTrue(!NativeVoiceSubagentResultSpeechJourney.validTimedEntry(entry))
        assertTrue(!NativeVoiceSubagentResultSpeechJourney.validTimedEntry(null))
    }

    @Test fun receivedPcmWithoutNewActualPlaybackCannotQualify() {
        assertTrue(!NativeVoiceSubagentResultSpeechJourney.playbackAdvanced(0, 0))
        assertTrue(!NativeVoiceSubagentResultSpeechJourney.playbackAdvanced(100, 100))
        assertTrue(!NativeVoiceSubagentResultSpeechJourney.playbackAdvanced(0, -1))
        assertTrue(NativeVoiceSubagentResultSpeechJourney.playbackAdvanced(101, 100))
    }

    @Test fun savedRevisionTextAndTimingChangesInvalidateTheProofIdentity() {
        val entry =
            JSONObject()
                .put("id", "a")
                .put("revision", 1)
                .put("text", "391 and133")
                .put("startMs", 100)
                .put("endMs", 200)
                .put("partial", true)
        val original = NativeVoiceSubagentResultSpeechJourney.timedEntryIdentity(entry)
        for ((field, value) in listOf("id" to "b", "revision" to 2, "text" to "391 and133.", "startMs" to 99, "endMs" to 201)) {
            val changed = JSONObject(entry.toString()).put(field, value)
            assertTrue(original != NativeVoiceSubagentResultSpeechJourney.timedEntryIdentity(changed))
        }
    }

    @Test fun resultCompletedDuringInspectorCloseIsRetainedBeforeAwaitStarts() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val gate = NativeVoiceResultSpeechGate(1, 0, 0, 1, 0, 0)
            var polls = 0
            val observer =
                NativeVoiceSubagentResultSpeechJourney.startObserver(scope) {
                    val step = polls++
                    val now = if (step == 0) 100L else 2_200L
                    val played = if (step == 0) 10L else 30L
                    val quiet =
                        gate.observe(
                            NativeVoiceResultSpeechGate.Observation(
                                now,
                                true,
                                1,
                                0,
                                0,
                                1,
                                "result/1",
                                played,
                                if (step == 0) 10 else 0,
                                NativeVoiceResultAudioActivity.Snapshot(step + 1L, 1, 1, 100, false, now),
                            ),
                        )
                    if (quiet && NativeVoiceSubagentResultSpeechJourney.playbackAdvanced(played, 0)) {
                        JSONObject().put("played", played).put("baseline", 0)
                    } else {
                        null
                    }
                }
            try {
                // The test caller is occupied closing the inspector; polling must already be active.
                delay(500)
                assertTrue(observer.isCompleted)
                assertEquals(30L, observer.await().getLong("played"))
                val completedPolls = polls
                delay(150)
                assertEquals(completedPolls, polls)
            } finally {
                scope.cancel()
            }
        }

    @Test fun slowCanonicalFetchCannotBackdateTheObservedStabilityWindow() {
        val proof = NativeVoiceCanonicalStability()
        // Fetch starts at100ms but the identity is not observed until its response at3100ms.
        assertTrue(!proof.observe("entry/revision/text/timing", 3_100))
        assertTrue(!proof.observe("entry/revision/text/timing", 3_200))
        assertTrue(proof.observe("entry/revision/text/timing", 5_100))
        assertTrue(!proof.observe("entry/new-revision/text/timing", 5_200))
        assertTrue(!proof.observe(null, 9_000))
    }

    @Test fun voicedOutputArrivingDuringCanonicalFetchMustResetQuietBeforeSuccess() {
        val gate = NativeVoiceResultSpeechGate(1, 0, 0, 1, 0, 0)

        fun value(
            now: Long,
            voice: Long,
            lastVoice: Long,
        ) = NativeVoiceResultSpeechGate.Observation(
            now,
            true,
            1,
            0,
            0,
            1,
            "result/1",
            100,
            0,
            NativeVoiceResultAudioActivity.Snapshot(now, voice, voice, lastVoice, false, now),
        )
        assertTrue(!gate.observe(value(100, 1, 100)))
        assertTrue(gate.observe(value(2_200, 1, 100)))
        // A canonical fetch then blocks while another voiced frame arrives; pre-fetch true is stale.
        assertTrue(!gate.observe(value(2_300, 2, 2_300)))
        assertTrue(!gate.observe(value(4_200, 2, 2_300)))
        assertTrue(gate.observe(value(4_300, 2, 2_300)))
    }
}
