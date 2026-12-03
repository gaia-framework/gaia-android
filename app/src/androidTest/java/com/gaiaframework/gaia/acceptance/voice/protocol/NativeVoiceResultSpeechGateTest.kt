package com.gaiaframework.gaia

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gaiaframework.gaia.core.model.VoiceCaption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** No provider, UI, microphone, device playback or network; exercises the actual fixture guard. */
@RunWith(AndroidJUnit4::class)
class NativeVoiceResultSpeechGateTest {
    private fun audio(
        voice: Long = 1,
        last: Long = 0,
    ) = NativeVoiceResultAudioActivity.Snapshot(5, 5, voice, last, false)

    private fun observation(
        now: Long,
        voice: Long = 1,
        caption: String? = "entry/1",
        played: Long = 100,
        queued: Long = 0,
    ) = NativeVoiceResultSpeechGate.Observation(
        now,
        true,
        2,
        0,
        0,
        3,
        caption,
        played,
        queued,
        audio(
            voice,
            if (voice >
                1
            ) {
                now
            } else {
                0
            },
        ).copy(frames = now + 5, lastFrameMs = now),
    )

    private fun gate() = NativeVoiceResultSpeechGate(2, 0, 0, 3, 0, 0)

    @Test fun exactResultVariantsRejectMissingTruncatedAndWrongCodes() {
        for (text in listOf("CEDAR842", "CEDAR 842", "cedar eight four two", "CEDAR eight forty two", "CEDAR eight hundred forty two")) {
            assertTrue(text, NativeVoiceResultCaptionMatcher.matches(text, "CEDAR842"))
        }

        for (text in listOf("done", "CEDAR84", "CEDAR843", "CEDAR8429", "CEDAR eight four", "CEDAR eight four two one")) {
            assertFalse(text, NativeVoiceResultCaptionMatcher.matches(text, "CEDAR842"))
        }

        assertTrue(NativeVoiceResultCaptionMatcher.matches("The result is five hundred eighteen.", "518"))
        assertTrue(NativeVoiceResultCaptionMatcher.matches("The result is five hundred and eighteen.", "518"))
        assertFalse(NativeVoiceResultCaptionMatcher.matches("five hundred eighteen nine", "518"))
    }

    @Test fun oldPermissionAndRewritesAreNotFreshResults() {
        val old = VoiceCaption("a", "m", "assistant", "Permission CEDAR842", 1, 1, 2)

        assertEquals("", NativeVoiceResultSpeechJourney.freshText(old, old))
        assertEquals(
            " to run the lookup",
            NativeVoiceResultSpeechJourney.freshText(old.copy(text = old.text + " to run the lookup", revision = 2), old),
        )
        assertEquals("", NativeVoiceResultSpeechJourney.freshText(old.copy(text = "CEDAR842 result", revision = 2), old))
    }

    @Test fun halfSecondPauseThenVoicedTailCannotFinish() {
        val guard = gate()

        assertFalse(guard.observe(observation(0)))
        assertFalse(guard.observe(observation(500)))
        assertFalse(guard.observe(observation(750, voice = 2)))
        assertFalse(guard.observe(observation(2_500, voice = 2).copy(activity = audio(2, 750).copy(frames = 3_000, lastFrameMs = 2_500))))
        assertTrue(guard.observe(observation(2_750, voice = 2).copy(activity = audio(2, 750).copy(frames = 3_001, lastFrameMs = 2_750))))
    }

    @Test fun revisionAndContinuousVoiceResetQuiescence() {
        val guard = gate()

        assertFalse(guard.observe(observation(0)))
        assertFalse(guard.observe(observation(1_900, caption = "entry/2")))
        assertFalse(guard.observe(observation(3_899, caption = "entry/2")))
        assertTrue(guard.observe(observation(3_900, caption = "entry/2")))

        val speech = gate()

        for (index in 0..20) assertFalse(speech.observe(observation(index * 250L, voice = index + 1L)))
    }

    @Test fun quietFramesCanContinueButCapturedPlaybackBoundaryMustDrain() {
        val guard = gate()

        assertFalse(guard.observe(observation(0, played = 100, queued = 100)))
        assertFalse(guard.observe(observation(2_000, played = 199, queued = 100)))
        assertTrue(guard.observe(observation(2_250, played = 200, queued = 100)))
    }

    @Test fun oldAudioOrAbsentCaptionCannotFinish() {
        assertFalse(gate().observe(observation(2_500).copy(activity = audio(0))))
        assertFalse(gate().observe(observation(2_500, caption = null)))
    }

    @Test fun callEndFailureEpochClearDiscardAndGenerationInvalidate() {
        val changed =
            listOf(
                observation(1).copy(active = false),
                observation(1).copy(epoch = 3),
                observation(1).copy(clears = 1),
                observation(1).copy(discarded = 1),
                observation(1).copy(generation = 4),
                observation(1).copy(activity = audio().copy(invalid = true)),
            )
        for (value in changed) expectFailure { gate().observe(value) }
    }

    @Test fun missingResultHitsBoundedDeadline() {
        expectFailure { gate().observe(observation(45_001, caption = null)) }
    }

    @Test fun malformedPcmAndGenuinelyNonzeroQuietRemainDistinct() {
        val activity = NativeVoiceResultAudioActivity()
        activity.observe(byteArrayOf(1, 0, 1, 0), 24_000, 1, 10)

        assertEquals(1L, activity.snapshot().nonzeroFrames)
        assertEquals(0L, activity.snapshot().voicedFrames)
        activity.observe(byteArrayOf(0, 1, 0, 1), 48_000, 2, 20)
        assertEquals(1L, activity.snapshot().voicedFrames)
        assertEquals(20L, activity.snapshot().lastVoicedMs)

        for ((rate, channels) in listOf(0 to 1, 24_000 to 0, 24_000 to 3, 12_345 to 1)) {
            val malformed = NativeVoiceResultAudioActivity()
            malformed.observe(byteArrayOf(1, 0), rate, channels, 1)

            assertTrue(malformed.snapshot().invalid)
        }

        val malformed = NativeVoiceResultAudioActivity()
        malformed.observe(byteArrayOf(1), 24_000, 1, 1)

        assertTrue(malformed.snapshot().invalid)
    }

    @Test fun stoppedCallbacksNeverBecomeQuietEvidence() {
        val guard = gate()

        assertFalse(guard.observe(observation(0)))
        assertFalse(guard.observe(observation(2_500).copy(activity = audio().copy(lastFrameMs = 0))))
    }

    @Test fun innerGapBlocksIntervalButTrailingGapKeepsPartialUsable() {
        assertTrue(NativeVoiceResultIntervalCoverage.covers(100.0, 200.0, 0, 10_000, 24_000, listOf(4_800L to 9_600L)))
        assertFalse(NativeVoiceResultIntervalCoverage.covers(100.0, 200.0, 0, 10_000, 24_000, listOf(4_799L to 9_600L)))
        assertFalse(NativeVoiceResultIntervalCoverage.covers(100.0, 200.0, 2_401, 10_000, 24_000, emptyList()))
        assertFalse(NativeVoiceResultIntervalCoverage.covers(Double.NaN, 200.0, 0, 10_000, 24_000, emptyList()))
        assertFalse(NativeVoiceResultIntervalCoverage.covers(200.0, 100.0, 0, 10_000, 24_000, emptyList()))
        assertFalse(NativeVoiceResultIntervalCoverage.covers(100.0, 200.0, 0, 10_000, 48_000, emptyList()))
    }

    @Test fun savedProofCannotSurviveNewVoiceOrChangedCaption() {
        val proof = NativeVoiceResultSpeechProof()
        proof.save("entry/1", 10)

        assertTrue(proof.current(true, "entry/1", 10))
        assertFalse(proof.current(false, "entry/1", 11))
        assertFalse(proof.current(true, "entry/1", 11))
        proof.save("entry/1", 11)
        assertFalse(proof.current(true, "entry/2", 11))
        assertFalse(proof.current(true, "entry/1", 11))
    }

    @Test fun observerCostIsReportedForMaximumSocketFrame() {
        val pcm = ByteArray(1_732) { index -> if (index % 2 == 0) 1 else 0 }
        val activity = NativeVoiceResultAudioActivity()
        repeat(500) { activity.observe(pcm, 24_000, 1, it.toLong()) }
        val wall = System.nanoTime()
        val cpu = android.os.Debug.threadCpuTimeNanos()
        repeat(5_000) { activity.observe(pcm, 24_000, 1, it.toLong()) }
        val cpuNs = android.os.Debug.threadCpuTimeNanos() - cpu
        val wallNs = System.nanoTime() - wall
        val receipt =
            android.os.Bundle().apply {
                putString(
                    "stream",
                    "result_observer_cost: frames=5000,samplesPerFrame=866,cpuNs=$cpuNs,wallNs=$wallNs,averageCpuNs=${cpuNs / 5_000}",
                )
            }
        androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation()
            .sendStatus(0, receipt)
        assertEquals(5_500L, activity.snapshot().frames)
        assertTrue("Observer exceeds 0.2ms average thread CPU per maximum frame", cpuNs / 5_000 < 200_000)
    }

    @Test fun ownedSnapshotEnvelopeRequiresExactSessionAndTimedEntry() {
        val caption = VoiceCaption("entry", "message", "assistant", "CEDAR842", 3, 1, 2)
        val entry =
            org.json
                .JSONObject()
                .put(
                    "id",
                    "entry",
                ).put("epoch", 2)
                .put("revision", 3)
                .put("text", "CEDAR842")
                .put("startMs", 100)
                .put("endMs", 200)
        val session =
            org.json
                .JSONObject()
                .put("sessionId", "owned")
                .put("epoch", 2)
                .put("generation", 4)
                .put("status", "active")
        val envelope =
            org.json
                .JSONObject()
                .put(
                    "session",
                    session,
                ).put("entries", org.json.JSONArray().put(entry))
                .put("tasks", org.json.JSONArray())
        assertEquals(entry, NativeVoiceResultSpeechJourney.resultEntry(envelope, "owned", 2, 4, caption))
        assertEquals(null, NativeVoiceResultSpeechJourney.resultEntry(envelope, "owned", 2, 4, caption.copy(revision = 4)))
        entry.remove("endMs")
        assertEquals(null, NativeVoiceResultSpeechJourney.resultEntry(envelope, "owned", 2, 4, caption))
        entry.put("endMs", "200")
        assertEquals(null, NativeVoiceResultSpeechJourney.resultEntry(envelope, "owned", 2, 4, caption))
        expectFailure { NativeVoiceResultSpeechJourney.resultEntry(envelope, "other", 2, 4, caption) }
        expectFailure { NativeVoiceResultSpeechJourney.resultEntry(envelope, "owned", 2, 5, caption) }
        session.put("status", "closed")
        expectFailure { NativeVoiceResultSpeechJourney.resultEntry(envelope, "owned", 2, 4, caption) }
    }

    @Test fun savedReplayCannotFallBackToSessionOrStaleRevision() {
        val caption = VoiceCaption("entry", "message", "assistant", "CEDAR842", 3, 1, 2)
        val replay =
            com.gaiaframework.gaia.core.model.VoiceEntryReplay(
                "owned",
                "entry",
                "message",
                3,
                "partial",
                "source_gap",
                "media",
                null,
            )
        assertTrue(NativeVoiceResultSpeechJourney.replayMatches(replay, "owned", caption))

        for (wrong in listOf(
            replay.copy(scope = "session"),
            replay.copy(revision = 2),
            replay.copy(entryId = "other"),
            replay.copy(mediaId = null),
            replay.copy(status = "preparing"),
        )) {
            assertFalse(NativeVoiceResultSpeechJourney.replayMatches(wrong, "owned", caption))
        }
    }

    @Test fun malformedCoverageBoundsCannotBeEvidence() {
        for ((start, end) in listOf(-1L to 10_000L, 10_000L to 10_000L, 10_000L to 0L)) {
            assertFalse(NativeVoiceResultIntervalCoverage.covers(100.0, 200.0, start, end, 24_000, emptyList()))
        }

        for (gap in listOf(-1L to 100L, 100L to 100L, 200L to 100L, 1_000L to 10_001L)) {
            assertFalse(NativeVoiceResultIntervalCoverage.covers(100.0, 200.0, 0, 10_000, 24_000, listOf(gap)))
        }

        assertFalse(NativeVoiceResultIntervalCoverage.covers(100.0, Double.MAX_VALUE, 0, Long.MAX_VALUE, 24_000, emptyList()))
    }

    @Test fun stagedArchiveMayPrepareDuringLiveButMustQualifyAfterEnd() {
        val caption = VoiceCaption("entry", "message", "assistant", "ORCHID-731", 5, 1, 1)
        val observation = org.json.JSONObject().put("expectedCaptionIntervalCovered", false)
        val expected = NativeVoiceResultArchiveExpectation("owned", caption, 17_800.0, 19_000.0, observation)
        val preparing =
            com.gaiaframework.gaia.core.model
                .VoiceEntryReplay("owned", "entry", "message", 5, "preparing", null, null, null)
        assertFalse(NativeVoiceResultArchiveVerifier.readyReplay(preparing, expected))
        assertFalse(observation.getBoolean("expectedCaptionIntervalCovered"))

        val partial =
            preparing.copy(
                status = "partial",
                mediaId = "saved",
                coverage =
                    com.gaiaframework.gaia.core.model.VoiceClipCoverage(
                        423_600,
                        512_400,
                        24_000,
                        listOf(
                            com.gaiaframework.gaia.core.model
                                .VoiceClipGap(504_000, 508_800),
                        ),
                    ),
            )
        assertTrue(NativeVoiceResultArchiveVerifier.readyReplay(partial, expected))
        expectFailure { NativeVoiceResultArchiveVerifier.readyReplay(partial.copy(mediaId = null), expected) }
        expectFailure { NativeVoiceResultArchiveVerifier.readyReplay(partial.copy(coverage = null), expected) }
        expectFailure {
            NativeVoiceResultArchiveVerifier.readyReplay(
                partial.copy(
                    coverage =
                        partial.coverage?.copy(
                            gaps =
                                listOf(
                                    com.gaiaframework.gaia.core.model
                                        .VoiceClipGap(427_201, 427_202),
                                ),
                        ),
                ),
                expected,
            )
        }
    }

    @Test fun closedArchiveRetainsOldEpochButRejectsRevisionTextTimingOrSessionChanges() {
        val caption = VoiceCaption("entry", "message", "assistant", "ORCHID-731", 5, 1, 1)
        val expected = NativeVoiceResultArchiveExpectation("owned", caption, 100.0, 200.0, org.json.JSONObject())
        val entry =
            org.json
                .JSONObject()
                .put(
                    "id",
                    "entry",
                ).put("epoch", 1)
                .put("revision", 5)
                .put("text", "ORCHID-731")
                .put("startMs", 100)
                .put("endMs", 200)
        val session =
            org.json
                .JSONObject()
                .put("sessionId", "owned")
                .put("epoch", 2)
                .put("generation", 2)
                .put("status", "closed")
        val response =
            org.json
                .JSONObject()
                .put("session", session)
                .put("entries", org.json.JSONArray().put(entry))
        assertEquals(entry, NativeVoiceResultArchiveVerifier.closedEntry(response, expected))

        for ((field, value) in listOf("revision" to 6, "epoch" to 2, "text" to "ORCHID-731 extra", "endMs" to 201)) {
            val changed = org.json.JSONObject(entry.toString()).put(field, value)
            response.put("entries", org.json.JSONArray().put(changed))
            expectFailure { NativeVoiceResultArchiveVerifier.closedEntry(response, expected) }
        }
        response.put("entries", org.json.JSONArray())
        expectFailure { NativeVoiceResultArchiveVerifier.closedEntry(response, expected) }
        response.put("entries", org.json.JSONArray().put(entry))
        session.put("status", "active")
        expectFailure { NativeVoiceResultArchiveVerifier.closedEntry(response, expected) }
        session.put("status", "closed").put("sessionId", "other")
        expectFailure { NativeVoiceResultArchiveVerifier.closedEntry(response, expected) }
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected guard rejection")
        } catch (_: IllegalStateException) {
            // Expected explicit failure, never an unqualified success.
        }
    }
}
