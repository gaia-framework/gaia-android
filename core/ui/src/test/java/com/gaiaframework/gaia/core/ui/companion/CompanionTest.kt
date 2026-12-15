package com.gaiaframework.gaia.core.ui.companion

import com.gaiaframework.gaia.core.domain.companion.CompanionService
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.BackgroundCompanion
import com.gaiaframework.gaia.core.model.CompanionPreferences
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.VoiceTypedInput
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class CompanionTest {
    private val prefs = CompanionPreferences()
    private val service = TestService()
    private val director = CompanionDirector(service)
    private val event = MotionEvent("turn", "run", "chat")

    @Test
    fun partialWaitsForReplyAndUsesLateFinal() =
        runBlocking {
            var line = VoiceCaption("new", "", "user", "part", 1, 3, 1, partial = true)
            val session = VoiceSessionState(captions = listOf(line))
            assertTrue(session.awaitingFinal(line))
            val reply = line.copy(id = "reply", speaker = "assistant", index = 4)
            assertFalse(session.copy(captions = listOf(line, reply)).awaitingFinal(line))
            launch {
                delay(30)
                line = line.copy(text = "final", revision = 2, partial = false)
            }
            director.perform("call", { listOf(line) }, null, prefs) {}
            val request = service.requests.single()
            val lineSent = request.getValue("lines").jsonArray.single()
            val text = lineSent.jsonObject.getValue("text")
            assertEquals("final", text.jsonPrimitive.content)
        }

    @Test
    fun retryOnceForTransientFailureOnly() {
        assertEquals(1, nextAttempt(0, true))
        assertEquals(2, nextAttempt(1, true))
        assertEquals(2, nextAttempt(0, false))
    }

    @Test
    fun startupAndQuietGapsRespectTurnBoundaries() {
        val window = VoiceActivation()
        val line = VoiceCaption("a", "", "user", "question", 1, 0, 1)
        assertTrue(window.fresh(line, 10, false))
        assertFalse(window.fresh(line, 2410, false))
        assertFalse(window.fresh(line, 2500, true))
        assertFalse(window.fresh(line.copy(revision = 2), 2510, false))
        val reply = line.copy(id = "b", speaker = "assistant")
        val state = VoiceSessionState(connection = VoiceConnectionState.ACTIVE, captions = listOf(line, reply))
        assertEquals("idle", state.livePose(false).phase)
        assertEquals("attend", state.copy(captions = listOf(reply, line)).livePose(false).phase)
    }

    @Test
    fun sameTurnRevisionsSettleBeforeOneDecision() =
        runBlocking {
            val first = VoiceCaption("turn", "", "user", "It failed", 1, 0, 1)
            val revised = first.copy(text = "It failed but I fixed it", revision = 2)
            var caption = first
            val dialogue = { listOf(caption) }
            launch {
                delay(20)
                caption = revised
            }
            director.perform("call", dialogue, null, prefs) {}
            director.perform("call", dialogue, null, prefs) {}
            val request = service.requests.single()
            val line = request.getValue("lines").jsonArray.single()
            val text = line.jsonObject.getValue("text")
            assertEquals(revised.text, text.jsonPrimitive.content)
        }

    @Test
    fun interruptionDuringCaptionWaitSuppressesTheStaleTurn() =
        runBlocking {
            val first = VoiceCaption("turn", "", "user", "Wait", 1, 0, 1)
            var lines = listOf(first)
            launch {
                delay(20)
                lines = emptyList()
            }
            director.perform("call", { lines }, null, prefs) {}
            assertTrue(service.requests.isEmpty())
        }

    @Test
    fun voiceLimitsAndSanitizesCaptionsBeforeSending() =
        runBlocking {
            val caption = VoiceCaption("id", "user", "user", "private😀" + "a".repeat(479), 1, 0, 1)
            val voice = event.copy(voice = true, lines = List(6) { caption })
            val direction = director.direct(voice, prefs.copy(personalize = true))
            assertNotNull(direction)
            val sent = service.requests.single()
            assertEquals(setOf("style", "personalize", "lines"), sent.keys)
            assertEquals(4, sent.getValue("lines").jsonArray.size)
            assertEquals(
                "a".repeat(479),
                sent
                    .getValue("lines")
                    .jsonArray
                    .first()
                    .jsonObject
                    .getValue("text")
                    .jsonPrimitive.content,
            )
            assertFalse(Performance(direction = direction).snapshot(prefs).contains("private"))
            assertNull(director.direct(voice, prefs))
            assertEquals(1, service.requests.size)
        }

    @Test
    fun chatActivityHasNoTranscriptOrPersonalizationAndContextStaysInOneConversation() =
        runBlocking {
            director.direct(event, prefs)
            director.direct(event.copy(key = "approval", activity = "approval"), prefs.copy(personalize = true))
            director.direct(event.copy(key = "other", context = "other"), prefs)
            assertEquals(setOf("style", "personalize", "dialogue"), service.requests.first().keys)
            assertEquals(setOf("style", "activity", "previous", "recent"), service.requests[1].keys)
            assertEquals(
                setOf("gesture", "face"),
                service.requests[1]
                    .getValue("recent")
                    .jsonArray
                    .single()
                    .jsonObject.keys,
            )
            assertEquals(service.requests.first(), service.requests.last())
        }

    @Test
    fun disabledAndStillSkipRequestsAndUnavailableLunaIsOptional() =
        runBlocking {
            assertNull(director.direct(event, prefs.copy(enabled = false)))
            assertNull(director.direct(event, prefs.copy(still = true)))
            assertTrue(service.requests.isEmpty())
            service.failure = IOException()
            assertNull(director.direct(event, prefs))
            assertEquals(1, service.requests.size)
        }

    @Test(expected = CancellationException::class)
    fun cancellationPropagatesToDropInterruptedTurns() {
        runBlocking {
            service.failure = CancellationException()
            director.direct(event, prefs)
        }
    }

    @Test
    fun rejectsUnsupportedPosesAndUnorderedSequences() {
        val pose = service.response
        assertNull(CompanionMotion.sanitize(JsonObject(pose + ("gesture" to JsonPrimitive("unsupported")))))
        val step = JsonObject(pose + ("phase" to JsonPrimitive("bridge")))
        val bad = JsonObject(pose + ("sequence" to kotlinx.serialization.json.JsonArray(listOf(step, step))))
        assertNull(CompanionMotion.sanitize(bad))
        val good = JsonObject(pose + ("sequence" to kotlinx.serialization.json.JsonArray(listOf(step))))
        assertNotNull(CompanionMotion.sanitize(good))
        assertFalse("extra" in checkNotNull(CompanionMotion.sanitize(good)))
    }

    @Test
    fun backgroundWorkOnlyAppearsWhenExpected() {
        val work = Work(Run("run", "chat", RunStatus.RUNNING), started = 0L)
        assertFalse(work.background(BackgroundCompanion.All, 2900))
        assertTrue(work.background(BackgroundCompanion.All, 3100))
        assertFalse(work.background(BackgroundCompanion.Important, 5000))
        val approval = work.copy(run = work.run.copy(status = RunStatus.WAITING_FOR_APPROVAL))
        assertTrue(approval.background(BackgroundCompanion.Important, 5000))
        assertFalse(approval.background(BackgroundCompanion.Off, 5000))
        assertTrue(work.copy(ended = 1000).background(BackgroundCompanion.All, 7600))
        assertFalse(work.copy(ended = 1000, shownAt = 1000).background(BackgroundCompanion.All, 7600))
    }

    @Test
    fun standaloneDoesNotBelongToAChatAndInlineKeepsItsOrigin() {
        val call = VoiceSessionState(connection = VoiceConnectionState.ACTIVE)
        assertNull(call.inlineOwner("another-chat"))
        val inline = call.copy(mode = VoiceSessionMode.Inline)
        assertEquals("initial", inline.inlineOwner("initial"))
        assertEquals("gaia-live", inline.copy(conversationId = "gaia-live").inlineOwner("initial"))
        assertNull(inline.copy(connection = VoiceConnectionState.IDLE).inlineOwner("initial"))
    }

    @Test
    fun minimizingRetainsTheCaptionWindowButReEnablingStartsFresh() {
        val existing = VoiceCaption("prior", "prior", "user", "Private", 1, 0, 1)
        val current = VoiceCaption("new", "new", "user", "Welcome", 1, 1, 1)
        val state = MutableStateFlow(VoiceSessionState(connection = VoiceConnectionState.ACTIVE, captions = listOf(existing)))
        val voice = mockk<VoiceSessions>()
        every { voice.state } returns state
        every { voice.navigation } returns null
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val controller = CompanionController(service, voice, { error("Unexpected task lookup") }, scope)
            controller.showCall(true)
            state.value = state.value.copy(captions = listOf(existing, current))
            controller.showCall(true)
            assertEquals(listOf(current), state.value.dialogue(controller.activation))
            controller.change(prefs.copy(enabled = false))
            val disabled = current.copy(id = "disabled", messageId = "disabled")
            state.value = state.value.copy(captions = state.value.captions + disabled)
            controller.change(prefs)
            assertTrue(controller.visibleCall)
            assertTrue(state.value.dialogue(controller.activation).isEmpty())
            controller.change(prefs.copy(still = true))
            val still = disabled.copy(id = "still", messageId = "still")
            state.value = state.value.copy(captions = state.value.captions + still)
            controller.change(prefs)
            assertTrue(state.value.dialogue(controller.activation).isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun enablingMidCallExcludesPastSpeechAndTypedMessagesEvenWhenReplayed() =
        runBlocking {
            val previous = VoiceCaption("previous", "voice", "user", "not shared", 1, 0, 1)
            val typed = VoiceTypedInput("typed", "private", afterCaptionId = previous.id)
            val before = VoiceSessionState(captions = listOf(previous), typedInputs = listOf(typed))
            val activation = VoiceActivation(before)
            assertTrue(before.dialogue(activation).isEmpty())
            val replay =
                before.copy(
                    captions =
                        listOf(
                            previous.copy(revision = 2),
                            VoiceCaption("saved", typed.messageId, "user", typed.text, 1, 1, 1),
                        ),
                )
            assertTrue(replay.dialogue(activation).isEmpty())
            val latest = VoiceCaption("new", "new", "user", "Hello", 1, 2, 1)
            val after = replay.copy(captions = replay.captions + latest)
            director.direct(event.copy(voice = true, lines = after.dialogue(activation)), prefs)
            val sent =
                service.requests
                    .single()
                    .getValue("lines")
                    .jsonArray
                    .single()
                    .jsonObject
            assertEquals("Hello", sent.getValue("text").jsonPrimitive.content)
            assertTrue(after.dialogue(VoiceActivation(after)).isEmpty())
        }

    @Test
    fun newTypedInputAfterAnExcludedCaptionStillBelongsToTheActiveWindow() {
        val previous = VoiceCaption("last", "message", "assistant", "previous reply", 1, 0, 1)
        val before = VoiceSessionState(captions = listOf(previous))
        val typed = VoiceTypedInput("new", "Hi", afterCaptionId = previous.id)
        val after = before.copy(typedInputs = listOf(typed))
        assertEquals(typed.messageId, after.dialogue(VoiceActivation(before)).single().id)
    }

    @Test
    fun historicTaskIdsDoNotKeepTheMinimizedCallBusy() {
        val session = VoiceSessionState(connection = VoiceConnectionState.ACTIVE, taskRunIds = listOf("run"))
        val task = Run("run", "chat", RunStatus.RUNNING)
        val unreviewed: Run? = null
        assertNull(unreviewed.voiceActivity())
        assertEquals("attend", session.livePose(unreviewed.voiceActivity() == "working").phase)
        assertEquals("busy", session.livePose(task.voiceActivity() == "working").phase)
        assertEquals("approval", task.copy(status = RunStatus.WAITING_FOR_APPROVAL).voiceActivity())
        assertEquals("completed", task.copy(status = RunStatus.COMPLETED).voiceActivity())
    }

    @Test
    fun realtimeUsesAudioAndTypedInputIsIncludedOnce() {
        val session =
            VoiceSessionState(
                connection = VoiceConnectionState.ACTIVE,
                outputLevel = 0.6f,
                typedInputs = listOf(VoiceTypedInput("typed", "Hi")),
            )
        assertEquals("speaking", session.livePose(false).phase)
        assertEquals("attend", session.copy(outputMuted = true).livePose(false).phase)
        assertEquals("typed", session.dialogue().single().id)
        val saved = session.copy(captions = session.dialogue())
        assertEquals("typed", saved.dialogue().single().id)
    }
}

internal class TestService : CompanionService {
    val requests = mutableListOf<JsonObject>()
    var failure: Exception? = null
    val response =
        Json
            .parseToJsonElement(
                """{"gesture":"wave","face":"Happy","mood":"warm","delivery":"light","style":"balanced","extra":"private"}""",
            ).jsonObject

    override suspend fun load() = CompanionPreferences()

    override fun save(preferences: CompanionPreferences) = Unit

    override suspend fun decide(
        voice: Boolean,
        id: String,
        request: JsonObject,
    ): JsonObject {
        requests.add(request)
        failure?.let { throw it }
        return response
    }
}
