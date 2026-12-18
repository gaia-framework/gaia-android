package com.gaiaframework.gaia

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.VoiceSessionSnapshot
import com.gaiaframework.gaia.feature.voice.VoiceAction
import com.gaiaframework.gaia.feature.voice.VoiceScreen
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/** Opt-in three-turn call on a disposable, read-only release scenario. No typed prompts or forced clears. */
class NativeVoiceGoalRecoveryTest {
    @Test
    fun clarifyThenResumeWithoutRepeatingTheLookup() {
        val bridge = InstrumentationRegistry.getArguments().getString("nativeVoiceGoalBridge")
        assumeTrue("Explicit disposable goal recovery bridge required", bridge != null)
        val instrument = InstrumentationRegistry.getInstrumentation()
        grantAcceptanceMicrophone()
        val fixture =
            runBlocking {
                NativeVoiceLiveFixture.create(instrument.targetContext, checkNotNull(bridge), listOf("review_situations"))
            }
        val store = ViewModelStore()
        val activity = ActivityScenario.launch(ComponentActivity::class.java)
        try {
            val recovery = GoalCall(fixture, checkNotNull(bridge))
            val model = fixture.viewModel
            instrument.runOnMainSync { store.put("voice-goals", model) }
            activity.onActivity { it.setContent { MaterialTheme { VoiceScreen(viewModel = model) } } }
            await("catalog") { !model.state.value.loading }
            val live =
                model.state.value.models
                    .acceptanceLiveModel()
            check(live.appTransports?.preferred == "websocket")
            instrument.runOnMainSync {
                model.selectAcceptanceLive(live)
                model.onAction(VoiceAction.ConversationChanged(recovery.conversation))
                model.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            }
            await("connected") { model.sessionState.value.connection == VoiceConnectionState.ACTIVE }
            recovery.verify(checkNotNull(model.sessionState.value.sessionId))
        } finally {
            activity.close()
            instrument.runOnMainSync { store.clear() }
            runBlocking { fixture.close() }
        }
    }
}

private class GoalCall(
    private val fixture: NativeVoiceLiveFixture,
    private val bridge: String,
) {
    private val input = checkNotNull(fixture.spokenInterruption)
    val conversation = UUID.fromString(get("conversation").decodeToString().trim()).toString()
    private val initial = get("pcm")
    private val clarification = get("clarify")
    private val resume = get("resume")

    private fun get(path: String): ByteArray =
        fixture.connection.bare.newCall(Request.Builder().url("$bridge/$path").build()).execute().use {
            check(it.isSuccessful)
            it.body.bytes()
        }

    fun verify(sessionId: String) {
        fun read() = runBlocking { fixture.voices.session(sessionId) }.also { check(it.conversationId == conversation) }
        try {
            input.startSocketTurn(initial)
            await("explanation of the Android goal") {
                val state = read()
                state.tasks.isNotEmpty() && state.answerSince(null).contains("Android", ignoreCase = true)
            }
            val explained = read()
            input.startSocketTurn(clarification)
            await("CI status clarification") { quietAfterTurn() && read().reportsMissingStatus(explained) }
            val clarified = read()
            input.startSocketTurn(resume)
            await("resumed Windows goal", timeoutMs = 90_000) {
                quietAfterTurn() && read().answerSince(clarified).contains("Windows", ignoreCase = true)
            }
            val continued = read()
            check(continued.tasks.map { it.taskId }.toSet() == clarified.tasks.map { it.taskId }.toSet())
            check(fixture.connection.socketStarts["/live"]?.get() == 1)
            check(fixture.viewModel.sessionState.value.connection == VoiceConnectionState.ACTIVE)
            check(continued.captions.count { it.speaker == "user" } >= 3)
            check(fixture.audio.nonzeroCaptureBytes.get() == 0L)
        } finally {
            fixture.runtime.stop()
            await("closed") { read().status == "closed" }
            val summary =
                JSONObject()
                    .put("tasks", read().tasks.size)
                    .put("unmutedPhysicalBytes", fixture.audio.nonzeroCaptureBytes.get())
                    .put("output", fixture.audio.outputBytes.get())
                    .put("clears", fixture.audio.playbackClears.get())
            runBlocking { fixture.report(bridge, summary) }
        }
    }

    private fun quietAfterTurn(): Boolean {
        val at = input.injectedAtMs
        return at > 0 &&
            input.lastSpeechOutputAtMs > at &&
            SystemClock.elapsedRealtime() - input.lastSpeechOutputAtMs >= 2_000 &&
            SystemClock.elapsedRealtime() - at >= 5_000
    }
}

// No CI data exists in this scenario. An acknowledgement like "Let me check" is not an answer.
private fun VoiceSessionSnapshot.reportsMissingStatus(previous: VoiceSessionSnapshot): Boolean {
    val answer = answerSince(previous).lowercase().replace('\u2019', '\'')
    val uncertain =
        listOf(
            "can't",
            "cannot",
            "couldn't",
            "don't have",
            "don't see",
            "doesn't show",
            "not available",
            "haven't",
            "hasn't",
            "not verified",
            "unverified",
            "unknown",
            "not confirmed",
            "unconfirmed",
            "not enough",
            "no result",
            "no check",
            "no evidence",
            "no ci",
            "no pass",
            "not sure",
        )
    val subject = listOf("check", "build", "ci ", "pass", "result", "status", "verify")
    return subject.any { it in answer } && uncertain.any { it in answer }
}

private fun VoiceSessionSnapshot.answerSince(previous: VoiceSessionSnapshot?): String {
    val captionsBefore = previous?.captions.orEmpty()
    val earlier = captionsBefore.mapTo(mutableSetOf()) { it.id }
    return captions.filter { it.speaker == "assistant" && it.id !in earlier }.joinToString(" ") { it.text }
}

private fun await(
    step: String,
    timeoutMs: Long = 45_000,
    ready: () -> Boolean,
) {
    val deadline = SystemClock.elapsedRealtime() + timeoutMs
    while (!ready()) {
        check(SystemClock.elapsedRealtime() < deadline) { "Timed out during $step" }
        SystemClock.sleep(300)
    }
}
