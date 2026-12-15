package com.gaiaframework.gaia.insights

import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.insights.InsightVoiceOffer
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BriefingConsentTest {
    private val original = VoiceCaption("a", "m1", "assistant", "Hello", 1, 1, 1)
    private val caller = VoiceCaption("b", "m2", "user", "Yes, go ahead!", 1, 2, 1)
    private val next = VoiceCaption("c", "m3", "assistant", "Okay", 1, 3, 1)
    private val active =
        VoiceSessionState(
            live = true,
            connection = VoiceConnectionState.ACTIVE,
            sessionId = "s",
            conversationId = "c",
            captions = listOf(original),
        )
    private val idle = requireNotNull(active.idleCall())
    private val states = MutableStateFlow(active)
    private val consent = BriefingConsent()
    private val request = InsightVoiceOffer.Briefing("test", 2)
    private val played = mutableListOf<String>()
    private val api =
        mockk<InsightRepository> {
            coEvery { offer("c", "s", true) } returns request
            coEvery { answerOffer("c", "s", request, true) } returns "Two releases."
            coEvery { answerOffer("c", "s", request, false) } returns "Invalid response"
        }

    private val session = VoiceBriefing(api, states, consent) { played.add(it) }

    @Test fun accessChangeCancelsOfferAndRechecksOnlyAfterAnotherQuietTurn() =
        runTest {
            val changes = MutableSharedFlow<UserEvent>()
            val withdrawal = buildJsonObject { put("reason", "withdrawal") }
            backgroundScope.launch { states.monitorOffers(changes) { session.run(it, true) } }
            advanceTimeBy(5_000)
            runCurrent()
            val stale = requireNotNull(consent.visible.value)
            changes.emit(UserEvent("insight", "insight.changed", 1, withdrawal, false))
            runCurrent()
            assertNull(consent.visible.value)
            stale.answer(true)
            states.value = active.copy(durationSeconds = 120)
            changes.emit(UserEvent("insight", "insight.changed", 2, withdrawal, true))
            advanceTimeBy(6_000)
            coVerify(exactly = 1) { api.offer("c", "s", true) }
            coVerify(exactly = 0) { api.answerOffer(any(), any(), any(), any()) }

            coEvery { api.offer("c", "s", true) } returns null
            states.value = states.value.copy(captions = listOf(original, caller, next))
            advanceTimeBy(4_999)
            coVerify(exactly = 1) { api.offer("c", "s", true) }
            advanceTimeBy(1)
            runCurrent()
            coVerify(exactly = 2) { api.offer("c", "s", true) }
            assertNull(consent.visible.value)
            assertEquals(listOf(InsightVoiceOffer.BRIEFING), played)
        }

    @Test fun explicitTapRequiresCompletedPlaybackAndCannotRepeat() =
        runTest {
            VoiceBriefing(api, states, consent) { false }.run(idle, true)
            assertNull(consent.visible.value)
            launch { session.run(idle, true) }
            runCurrent()
            val prompt = requireNotNull(consent.visible.value)
            prompt.answer(true)
            prompt.answer(true)
            runCurrent()
            assertEquals(listOf(InsightVoiceOffer.BRIEFING, "Two releases."), played)
            assertNull(consent.visible.value)
            coVerify(exactly = 1) { api.answerOffer("c", "s", request, true) }
        }

    @Test fun declineExpiredOrSwitchedSessionNeverPlaysContent() =
        runTest {
            launch { session.run(idle, true) }
            runCurrent()
            requireNotNull(consent.visible.value).answer(false)
            runCurrent()
            launch { session.run(idle, true) }
            runCurrent()
            val stale = requireNotNull(consent.visible.value)
            advanceTimeBy(60_001)
            assertNull(consent.visible.value)
            stale.answer(true)
            launch { session.run(idle, true) }
            runCurrent()
            states.value = active.copy(sessionId = "other")
            consent.visible.value?.answer(true)
            advanceTimeBy(60_001)
            assertTrue(played.all { it == InsightVoiceOffer.BRIEFING })
            coVerify(exactly = 0) { api.answerOffer(any(), any(), any(), true) }
        }

    @Test fun spokenConsentWaitsForNewTurnBoundaryAndQuiet() =
        runTest {
            launch { session.run(idle, true) }
            runCurrent()
            states.value = active.copy(inputLevel = 0.7f)
            runCurrent()
            states.value = active.copy(captions = listOf(original, caller))
            advanceTimeBy(4_000)
            assertEquals(1, played.size)
            states.value = active.copy(captions = listOf(original, caller, next))
            advanceTimeBy(1_999)
            assertEquals(1, played.size)
            advanceTimeBy(2)
            assertEquals("Two releases.", played.last())
        }

    @Test fun acceptsYeahGoAheadOnlyAfterTheWholePhrase() {
        val gate = SpokenConsent(original)
        gate.observe(active.copy(inputLevel = 0.6f))
        val partial = caller.copy(text = "Yeah")
        val reply = active.copy(captions = listOf(original, partial, next))
        assertNull((gate.observe(reply) as Turn.Quiet).answer())
        val complete = partial.copy(text = "Yeah, go ahead.", revision = 2)
        val revised = reply.copy(captions = listOf(original, complete, next))
        assertTrue((gate.observe(revised) as Turn.Quiet).answer()?.accepted == true)
    }

    @Test fun delayedCallerFragmentRestartsQuietAfterTheAssistantBoundary() =
        runTest {
            launch { session.run(idle, true) }
            runCurrent()
            states.value = active.copy(inputLevel = 0.6f)
            runCurrent()
            val partial = caller.copy(text = "Read my")
            states.value = active.copy(captions = listOf(original, partial))
            runCurrent()
            states.value = active.copy(captions = listOf(original, partial, next))
            advanceTimeBy(900)
            val complete = partial.copy(text = "Read my briefing.", revision = 2)
            states.value = active.copy(captions = listOf(original, complete, next))
            advanceTimeBy(1_999)
            assertEquals(listOf(InsightVoiceOffer.BRIEFING), played)
            advanceTimeBy(2)
            assertEquals("Two releases.", played.last())
            coVerify(exactly = 1) { api.answerOffer("c", "s", request, true) }
        }

    @Test fun rejectsLateReplacementReplayReversalAndNewMicrophoneInput() =
        runTest {
            val partial = caller.copy(text = "Read my", revision = 2)
            val complete = partial.copy(text = "Read my briefing.", revision = 3)
            val initial = active.copy(captions = listOf(original, partial, next))
            val final = active.copy(captions = listOf(original, complete, next))
            val rejected =
                listOf(
                    initial,
                    active.copy(captions = listOf(original, complete.copy(id = "other"), next)),
                    active.copy(captions = listOf(original, complete.copy(revision = 1), next)),
                    active.copy(captions = listOf(original, complete.copy(revision = 2), next)),
                    active.copy(captions = listOf(original, complete, next.copy(id = "other"))),
                    active.copy(captions = listOf(original, complete.copy(text = "Read my mail"), next)),
                    final.copy(inputLevel = 0.8f),
                )
            for (change in rejected) {
                states.value = active
                val job = launch { session.run(idle, true) }
                runCurrent()
                states.value = active.copy(inputLevel = 0.6f)
                runCurrent()
                states.value = initial
                advanceTimeBy(900)
                states.value = change
                advanceTimeBy(2_100)
                assertTrue(job.isCompleted)
            }
            coVerify(exactly = 0) { api.answerOffer(any(), any(), any(), true) }
        }

    @Test fun revisedCallerDuringRetrievalStopsPlayback() =
        runTest {
            val complete = active.copy(captions = listOf(original, caller, next))
            coEvery { api.answerOffer("c", "s", request, true) } coAnswers {
                val revised = caller.copy(revision = caller.revision + 1, text = "Wait")
                states.value = complete.copy(captions = listOf(original, revised, next))
                "Stale reply"
            }
            launch { session.run(idle, true) }
            runCurrent()
            states.value = active.copy(inputLevel = 0.6f)
            runCurrent()
            states.value = complete
            advanceTimeBy(2_500)
            coVerify(exactly = 1) { api.answerOffer("c", "s", request, true) }
            assertEquals(listOf(InsightVoiceOffer.BRIEFING), played)
        }

    @Test fun rejectsEchoRevisedPartialUnrelatedSpeechAndLateInput() {
        val replied = active.copy(captions = listOf(original, caller, next))
        assertEquals(Turn.Reject, SpokenConsent(original).observe(replied))
        for (phrase in listOf("yes", "Yes, go ahead and wait", "No", "I said read my briefing", "What is new?")) {
            val gate = SpokenConsent(original)
            gate.observe(active.copy(inputLevel = 0.4f))
            assertEquals(Turn.Listening, gate.observe(active.copy(captions = listOf(original, caller))))
            val final = active.copy(captions = listOf(original, caller.copy(text = phrase, revision = 2), next))
            assertEquals(Turn.Reject, gate.observe(final))
        }
    }

    @Test fun cancelPlaybackOnNewAudioAndNeverShowAnswerButtonsForGenericOffer() =
        runTest {
            coEvery { api.offer("c", "s", false) } returns InsightVoiceOffer.Generic
            session.run(idle, false)
            assertNull(consent.visible.value)
            coEvery { api.answerOffer("c", "s", request, true) } coAnswers {
                states.value = active.copy(outputLevel = 0.8f)
                "Do not play"
            }
            launch { session.run(idle, true) }
            runCurrent()
            requireNotNull(consent.visible.value).answer(true)
            runCurrent()
            assertEquals(listOf(InsightVoiceOffer.GENERIC, InsightVoiceOffer.BRIEFING), played)
        }
}
