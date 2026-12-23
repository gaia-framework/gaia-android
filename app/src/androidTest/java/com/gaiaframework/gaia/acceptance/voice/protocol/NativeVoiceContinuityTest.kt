package com.gaiaframework.gaia

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.realtime.live.LivePlaybackPosition
import com.gaiaframework.gaia.core.realtime.live.LiveVoiceAudio
import com.gaiaframework.gaia.core.realtime.live.LiveVoiceAudioFactory
import com.gaiaframework.gaia.feature.voice.VoiceAction
import com.gaiaframework.gaia.feature.voice.VoiceScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.UUID

/** Opt-in local fixture. Real provider calls can be billable. Both speech turns must be synthetic. */
class NativeVoiceContinuityTest {
    @Test
    fun twoSpokenTurnsOverOneManagedCall() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("continuityVoiceBridge")
        assumeTrue("Explicit disposable voice fixture required", bridge != null)
        check(args.getString("nativeVoiceInterruption") == "true" && args.getString("nativeVoiceModelId") != null)
        val instrument = InstrumentationRegistry.getInstrumentation()
        instrument.targetContext.cacheDir
            .resolve("voice-continuity-failure.json")
            .delete()
        val sink = SyntheticOutput()
        val tools = listOf("get_recent_conversations", "search_conversations", "get_conversation_history")
        val fixture = runBlocking { NativeVoiceLiveFixture.create(instrument.targetContext, checkNotNull(bridge), tools, sink) }
        val store = ViewModelStore()
        val activity = ActivityScenario.launch(ComponentActivity::class.java)
        try {
            val scenario = SpokenContinuity(fixture, checkNotNull(bridge), sink)
            val model = fixture.viewModel
            instrument.runOnMainSync { store.put("continuity", model) }
            activity.onActivity { it.setContent { GaiaTheme(darkTheme = true) { Surface { VoiceScreen(viewModel = model) } } } }
            withVoiceDiagnostics(scenario::recordFailure) {
                scenario.await("voice catalog") { !model.state.value.loading }
                val live =
                    model.state.value.models
                        .acceptanceLiveModel()
                check(live.appTransports?.preferred == "websocket")
                val start = SystemClock.elapsedRealtime()
                instrument.runOnMainSync {
                    model.selectAcceptanceLive(live)
                    model.onAction(VoiceAction.ConversationChanged(scenario.conversation))
                    model.onAction(VoiceAction.Start(VoiceSessionMode.Call))
                }
                scenario.await("managed connection") { model.sessionState.value.connection == VoiceConnectionState.ACTIVE }
                scenario.verify(start)
            }
        } finally {
            fixture.runtime.stop()
            activity.close()
            instrument.runOnMainSync { store.clear() }
            runBlocking { fixture.close() }
        }
    }
}

private class SpokenContinuity(
    private val fixture: NativeVoiceLiveFixture,
    private val bridge: String,
    private val output: SyntheticOutput,
) {
    private val speaker = requireNotNull(fixture.spokenInterruption)
    private val state get() = fixture.viewModel.sessionState.value
    private val opened = SystemClock.elapsedRealtime()
    private val socketStartOffsets = JSONArray()
    private val turns = JSONArray()
    private var current: NativeVoiceTurnDiagnostics? = null
    private var stage = "initial"
    private var outputAtStart = 0L
    private val socketCount
        get() =
            fixture.connection.socketStarts.values
                .sumOf { it.get() }
    val conversation = UUID.fromString(get("conversation").decodeToString().trim()).toString()

    fun verify(started: Long) {
        val session = requireNotNull(state.sessionId)
        val report = JSONObject().put("readyMs", SystemClock.elapsedRealtime() - started)
        check(state.conversationId == conversation && state.live && !state.recordingActive)
        val first = get("pcm")
        val second = get("continue")
        output.take()
        val required =
            InstrumentationRegistry
                .getArguments()
                .getString("firstAnswerTerms")
                .orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        turn(first, 1, required)
        if (second.isNotEmpty()) turn(second, 2)
        check(state.sessionId == session)
        check(fixture.audio.mutedCaptureBytes.get() == 0L && fixture.audio.outputBytes.get() > 0L)
        val calls = socketCount
        val saved = runBlocking { fixture.voices.session(session) }
        check(saved.conversationId == conversation) { "Saved call changed conversation" }
        report
            .put("captions", saved.captions.size)
            .put("tasks", saved.tasks.size)
            .put("socketStarts", calls)
            .put("observedSocketStartsMs", socketStartOffsets)
            .put("turns", turns)
            .put("outputBytes", fixture.audio.outputBytes.get())
        fixture.runtime.stop()
        await("session close") { runBlocking { fixture.voices.session(session) }.status == "closed" }
        runBlocking { fixture.report(bridge, report) }
        check(calls == 1) { "Expected one uninterrupted socket, observed $calls starts at $socketStartOffsets ms" }
    }

    private fun turn(
        speech: ByteArray,
        number: Int,
        required: List<String> = emptyList(),
    ) {
        val diagnostics = NativeVoiceTurnDiagnostics()
        val previousCaptions = state.captions.size
        outputAtStart = fixture.audio.outputBytes.get()
        current = diagnostics
        fixture.observeSyntheticTurn(diagnostics)
        speaker.startSocketTurn(speech)
        await("response $number") {
            val now = SystemClock.elapsedRealtime()
            val at = speaker.injectedAtMs
            at > 0 &&
                speaker.lastSpeechOutputAtMs > at &&
                now - at > speech.size / 48 + 2500 &&
                now - speaker.lastSpeechOutputAtMs > 3000 &&
                state.captionPreviews.isEmpty() &&
                hasSpokenAnswer(previousCaptions, required) &&
                fixture.viewModel.reviewState.value.tasks.none {
                    it.run.status == RunStatus.QUEUED || it.run.status == RunStatus.RUNNING
                }
        }
        finishDiagnostics()
        val pcm = output.take()
        check(pcm.isNotEmpty())
        send("response$number", pcm)
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val screenshot = checkNotNull(automation.takeScreenshot())
        val bytes = ByteArrayOutputStream()
        check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, bytes))
        screenshot.recycle()
        send("screen$number", bytes.toByteArray())
    }

    private fun finishDiagnostics() {
        val turn = current ?: return
        fixture.observeSyntheticTurn(null)
        val capture = speaker.diagnosticSnapshot()
        turns.put(
            turn
                .snapshot()
                .put("armedMs", turn.startedMs - opened)
                .put("injectedMs", (speaker.injectedAtMs - turn.startedMs).coerceAtLeast(-1L))
                .put("sourceSamples", capture.getInt("sourceSamples"))
                .put("remainingSourceBytes", capture.getInt("remainingSourceBytes"))
                .put("lastSpeechOutputMs", (speaker.lastSpeechOutputAtMs - turn.startedMs).coerceAtLeast(-1L))
                .put("outputBytes", fixture.audio.outputBytes.get() - outputAtStart)
                .put("userCaptions", state.captions.count { it.speaker == "user" })
                .put("assistantCaptions", state.captions.count { it.speaker == "assistant" })
                .put("pendingCaptions", state.captionPreviews.size)
                .put("muted", state.muted),
        )
        current = null
    }

    fun recordFailure() {
        finishDiagnostics()
        // No exception text, titles, transcript, audio, auth or session identifiers.
        val result =
            JSONObject()
                .put("failedStage", stage)
                .put("connection", state.connection.name)
                .put("elapsedMs", SystemClock.elapsedRealtime() - opened)
                .put("socketStarts", socketCount)
                .put("observedSocketStartsMs", socketStartOffsets)
                .put("turns", turns)
                .toString()
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        runCatching { cache.resolve("voice-continuity-failure.json").writeText(result) }
        send("result", result.encodeToByteArray())
    }

    // A spoken acknowledgement can precede the retrieval task by several seconds.
    private fun hasSpokenAnswer(
        previousCaptions: Int,
        required: List<String>,
    ): Boolean {
        // Late audio from the preceding response cannot satisfy another turn.
        val captions = state.captions.drop(previousCaptions)
        if (captions.none { it.speaker == "user" && it.text.isNotBlank() }) return false
        val answer = captions.filter { it.speaker == "assistant" }.joinToString(" ") { it.text }
        if (answer.isBlank()) return false
        return required.all { answer.contains(it, ignoreCase = true) }
    }

    fun await(
        step: String,
        ready: () -> Boolean,
    ) {
        stage = step
        val until = SystemClock.elapsedRealtime() + 65_000
        while (true) {
            val count = socketCount
            while (socketStartOffsets.length() < count) socketStartOffsets.put(SystemClock.elapsedRealtime() - opened)
            fixture.audio.checkCapture()
            if (ready()) return
            check(state.connection != VoiceConnectionState.FAILED) { "Call failed during $step" }
            check(SystemClock.elapsedRealtime() < until) { "Timed out during $step" }
            SystemClock.sleep(350)
        }
    }

    private fun get(path: String): ByteArray =
        fixture.connection.bare.newCall(Request.Builder().url("$bridge/$path").build()).execute().use {
            check(it.isSuccessful)
            it.body.bytes()
        }

    private fun send(
        path: String,
        data: ByteArray,
    ) {
        val body = data.toRequestBody("application/octet-stream".toMediaType())
        fixture.connection.bare
            .newCall(
                Request
                    .Builder()
                    .url("$bridge/$path")
                    .post(body)
                    .build(),
            ).execute()
            .use {
                check(it.isSuccessful)
            }
        data.fill(0)
    }
}

/** The device surface never opens AudioRecord, requests permission or plays through a speaker. */
private class SyntheticOutput : LiveVoiceAudioFactory {
    private val reply = ByteArrayOutputStream()

    @Synchronized fun take(): ByteArray = reply.toByteArray().also { reply.reset() }

    @Synchronized private fun consume(bytes: ByteArray) {
        check(reply.size() + bytes.size <= 6_000_000)
        reply.write(bytes)
        bytes.fill(0)
    }

    override fun create(
        scope: CoroutineScope,
        onCapture: suspend (ByteArray) -> Boolean,
        onFailure: (String) -> Unit,
        onLevels: (Float, Float) -> Unit,
    ): LiveVoiceAudio =
        object : LiveVoiceAudio {
            @Volatile private var played = 0L

            override fun start() = Unit

            override fun setMuted(muted: Boolean) = Unit

            override fun tryPlay(bytes: ByteArray): Boolean {
                consume(bytes)
                played += bytes.size / 2
                return true
            }

            override fun position() = LivePlaybackPosition(played, 0, 0)

            override fun clearPlayback() = Unit

            override fun stop() = Unit
        }
}
