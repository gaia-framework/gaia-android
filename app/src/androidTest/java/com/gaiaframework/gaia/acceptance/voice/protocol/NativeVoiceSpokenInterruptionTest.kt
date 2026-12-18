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
import com.gaiaframework.gaia.feature.voice.VoiceAction
import com.gaiaframework.gaia.feature.voice.VoiceScreen
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Real provider barge-in through microphone PCM, with no typed stop or injected clear event. */
class NativeVoiceSpokenInterruptionTest {
    @Test
    fun separateSocketTurnsCannotOverlapOrReplayPriorSamples() {
        val spoken = NativeVoiceSpokenInterruption(byteArrayOf(0, 0))
        val chunk = ByteArray(4)
        spoken.startSocketTurn(byteArrayOf(1, 2, 3, 4))
        assertTrue(runCatching { spoken.startSocketTurn(byteArrayOf(9, 9)) }.isFailure)
        spoken.capture(chunk)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), chunk)
        spoken.startSocketTurn(byteArrayOf(5, 6))
        chunk.fill(0)
        spoken.capture(chunk)
        assertArrayEquals(byteArrayOf(5, 6, 0, 0), chunk)
        chunk.fill(0)
        spoken.capture(chunk)
        assertArrayEquals(ByteArray(4), chunk)
    }

    @Test
    fun inputWaitsForSpeechAndCannotSurviveDisposal() {
        val spoken = NativeVoiceSpokenInterruption(byteArrayOf(1, 2, 3, 4))
        val chunk = ByteArray(4)
        spoken.arm()
        spoken.observeOutput(ByteArray(9_600))
        spoken.capture(chunk)

        assertArrayEquals(ByteArray(4), chunk)

        val speech = ByteArray(9_600) { index -> if (index % 2 == 0) 0 else 8 }
        spoken.observeOutput(speech)
        spoken.capture(chunk)

        assertArrayEquals(byteArrayOf(1, 2, 3, 4), chunk)
        spoken.arm()
        spoken.observeOutput(speech)
        spoken.cancel()
        chunk.fill(0)
        spoken.capture(chunk)
        assertArrayEquals(ByteArray(4), chunk)
        assertEquals(0L, spoken.injectedAtMs)
    }

    @Test
    fun rtcCapturePreservesNativeRateChannelsAndDoesNotReplayTheFixture() {
        val spoken = NativeVoiceSpokenInterruption(byteArrayOf(0, 8, 0, 16))
        val buffer = ByteBuffer.allocateDirect(16).order(ByteOrder.LITTLE_ENDIAN)
        spoken.arm()
        spoken.captureRtc(buffer, 16, 48_000, 2)

        assertTrue((0 until 8).all { buffer.getShort(it * 2).toInt() == 0 })
        spoken.observeOutput(ByteArray(19_200) { index -> if (index % 2 == 0) 0 else 8 }, 48_000)
        spoken.captureRtc(buffer, 16, 48_000, 2)
        assertEquals(
            listOf(2048, 2048, 3072, 3072, 4096, 4096, 4096, 4096),
            (0 until 8).map { buffer.getShort(it * 2).toInt() },
        )
        spoken.captureRtc(buffer, 16, 48_000, 2)
        assertTrue((0 until 8).all { buffer.getShort(it * 2).toInt() == 0 })

        val before = spoken.diagnosticSnapshot()

        assertEquals(48_000, before.getInt("rtcFirstRate"))
        assertEquals(2, before.getInt("rtcFirstChannels"))
        assertEquals(3L, before.getLong("rtcCaptureCallbacks"))
        assertEquals(0, before.getInt("remainingSourceBytes"))
        assertTrue(before.getLong("clockAnchorUnixMs") > 0)
        assertTrue(before.getLong("injectedAtElapsedMs") >= before.getLong("clockAnchorElapsedMs"))
        assertEquals(false, before.getBoolean("rtcFormatChanged"))
        spoken.captureRtc(buffer, 8, 24_000, 1)

        val changed = spoken.diagnosticSnapshot()

        assertEquals(true, changed.getBoolean("rtcFormatChanged"))
        assertEquals(24_000, changed.getInt("rtcLastRate"))
        assertEquals(1, changed.getInt("rtcLastChannels"))
        assertEquals(16, changed.getInt("rtcMaxBytesRead"))
        // A snapshot must not change after another callback updates the fixture.
        assertEquals(3L, before.getLong("rtcCaptureCallbacks"))
        spoken.cancel()
        assertEquals(0L, spoken.injectedAtMs)
    }

    @Test
    fun syntheticPreencoderCaptureContainsOnlyOverwrittenSpeechAndBoundedZeroTail() {
        val spoken = NativeVoiceSpokenInterruption(byteArrayOf(0, 8, 0, 16), captureSyntheticRtc = true)
        val buffer = ByteBuffer.allocateDirect(16).order(ByteOrder.LITTLE_ENDIAN)

        for (index in 0 until 8) buffer.putShort(index * 2, 30_000)
        spoken.arm()
        spoken.captureRtc(buffer, 16, 48_000, 2)

        assertEquals(0, spoken.syntheticCaptureSnapshot().pcm.size)
        spoken.observeOutput(ByteArray(19_200) { index -> if (index % 2 == 0) 0 else 8 }, 48_000)
        spoken.captureRtc(buffer, 16, 48_000, 2)

        val before = spoken.syntheticCaptureSnapshot()

        assertArrayEquals(byteArrayOf(0, 8, 0, 8, 0, 12, 0, 12, 0, 16, 0, 16, 0, 16, 0, 16), before.pcm)
        assertEquals(48_000, before.metadata.getInt("sampleRate"))
        assertEquals(2, before.metadata.getInt("channels"))
        spoken.captureRtc(buffer, 16, 48_000, 2)
        assertArrayEquals(ByteArray(16), spoken.syntheticCaptureSnapshot().pcm.copyOfRange(16, 32))
        spoken.cancel()
        spoken.captureRtc(buffer, 16, 48_000, 2)
        assertEquals(32, spoken.syntheticCaptureSnapshot().pcm.size)
        assertEquals(16, before.pcm.size)
    }

    @Test
    fun syntheticCaptureBoundsFormatChangeAndCancellationWithoutChangingGeneratedInput() {
        val recorder = NativeVoiceSyntheticRtcCapture(maximumBytes = 16, tailMilliseconds = 0)
        val bytes = ByteBuffer.wrap(ByteArray(8) { 7 })
        recorder.observe(bytes, 8, 24_000, 1, true, true, 100)
        recorder.observe(bytes, 8, 24_000, 1, true, true, 110)
        recorder.observe(bytes, 8, 24_000, 1, true, false, 120)

        assertEquals(16, recorder.snapshot().pcm.size)
        assertTrue(recorder.snapshot().metadata.getBoolean("truncated"))
        assertArrayEquals(ByteArray(8) { 7 }, bytes.array())

        val changed = NativeVoiceSyntheticRtcCapture()
        changed.observe(bytes, 8, 24_000, 1, true, true, 100)
        changed.observe(bytes, 8, 48_000, 1, true, true, 110)

        assertEquals(8, changed.snapshot().pcm.size)
        assertTrue(changed.snapshot().metadata.getBoolean("invalidFormat"))
        changed.cancel()
        changed.observe(bytes, 8, 24_000, 1, true, false, 120)
        assertEquals(8, changed.snapshot().pcm.size)

        val invalid = NativeVoiceSyntheticRtcCapture()
        invalid.observe(bytes, 7, 24_000, 1, true, true, 100)

        assertTrue(invalid.snapshot().metadata.getBoolean("invalidFormat"))
    }

    @Test
    fun retiredSyntheticGenerationZerosInputWithoutConsumingOrRecording() {
        val spoken = NativeVoiceSpokenInterruption(byteArrayOf(0, 8, 0, 16), captureSyntheticRtc = true)
        var current = false
        val callback = NativeVoiceSyntheticCaptureCallback(spoken) { current }
        val buffer = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        spoken.callbackInstalled()
        spoken.arm()
        spoken.observeOutput(ByteArray(9_600) { index -> if (index % 2 == 0) 0 else 8 })

        for (index in 0 until 4) buffer.putShort(index * 2, 30_000)

        assertEquals(123L, callback.onBuffer(buffer, android.media.AudioFormat.ENCODING_PCM_16BIT, 1, 24_000, 8, 123))
        assertTrue((0 until 4).all { buffer.getShort(it * 2).toInt() == 0 })
        assertEquals(0L, spoken.diagnosticSnapshot().getLong("rtcCaptureCallbacks"))
        assertEquals(0, spoken.syntheticCaptureSnapshot().pcm.size)
        current = true
        callback.onBuffer(buffer, android.media.AudioFormat.ENCODING_PCM_16BIT, 1, 24_000, 8, 124)
        assertEquals(2048, buffer.getShort(0).toInt())
        assertEquals(8, spoken.syntheticCaptureSnapshot().pcm.size)
        current = false
        callback.onBuffer(buffer, android.media.AudioFormat.ENCODING_PCM_16BIT, 1, 24_000, 8, 125)
        assertEquals(8, spoken.syntheticCaptureSnapshot().pcm.size)
        assertTrue((0 until 4).all { buffer.getShort(it * 2).toInt() == 0 })
    }

    @Test
    fun syntheticDspBypassIsExplicitAndNeverChangesDefaultCaptureOptions() {
        val original =
            io.livekit.android.room.track
                .LocalAudioTrackOptions()

        assertTrue(original === syntheticCaptureOptions(original, false))

        val bypass = syntheticCaptureOptions(original, true)

        assertEquals(false, bypass.echoCancellation)
        assertEquals(false, bypass.noiseSuppression)
        assertEquals(false, bypass.autoGainControl)
        assertEquals(false, bypass.highPassFilter)
        assertEquals(false, bypass.typingNoiseDetection)

        val invalid = runCatching { NativeVoiceSpokenInterruption(byteArrayOf(0, 8), syntheticDspBypass = true) }

        assertTrue(invalid.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun syntheticInputStateKeepsSamplingAgeAndSnapshotOwnershipWithoutExportingRtpAddresses() {
        val state = NativeVoiceSyntheticInputState()
        state.latestTrack = NativeVoiceTrackInputFlags(true, "CONNECTED", 100, 102)
        state.record(110, NativeVoiceModelInputFlags(true, false, false), 960)
        val before = state.snapshot(false)
        state.latestTrack = NativeVoiceTrackInputFlags(false, "RECONNECTING", 120, 140)
        state.record(150, NativeVoiceModelInputFlags(true, true, false), 960)

        assertEquals(1, before.getJSONArray("frames").length())
        assertEquals(2, state.snapshot(false).getJSONArray("frames").length())

        val frame = before.getJSONArray("frames").getJSONObject(0)

        assertTrue(frame.getBoolean("trackEnabled"))
        assertEquals(102L, frame.getLong("trackReadCompletedAtElapsedMs"))
        assertEquals(110L, frame.getLong("callbackAtElapsedMs"))
        assertEquals(0, frame.getInt("preencoderByteOffset"))
        assertEquals(false, frame.getBoolean("modelMuted"))

        val stats =
            checkNotNull(
                syntheticMicrophoneRtpEvidence(
                    "remote-inbound-rtp",
                    mapOf(
                        "kind" to "audio",
                        "packetsLost" to 2L,
                        "jitter" to 0.01,
                        "address" to "must-not-export",
                        "token" to "must-not-export",
                    ),
                ),
            )
        assertEquals(2L, stats.getLong("packetsLost"))
        assertEquals(false, stats.has("address"))
        assertEquals(false, stats.has("token"))
        assertEquals(null, syntheticMicrophoneRtpEvidence("local-candidate", mapOf("address" to "must-not-export")))
    }

    @Test
    fun spokenStopYieldsAssistantAndCallContinues() {
        val bridge = InstrumentationRegistry.getArguments().getString("nativeVoiceBridge")
        assumeTrue("Explicit disposable spoken-input host required", bridge != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        grantAcceptanceMicrophone()
        val fixture = runBlocking { NativeVoiceLiveFixture.create(instrumentation.targetContext, checkNotNull(bridge)) }
        val spoken = checkNotNull(fixture.spokenInterruption)
        val model = fixture.viewModel
        spoken.modelInputFlags = {
            val state = model.sessionState.value
            NativeVoiceModelInputFlags(state.connection == VoiceConnectionState.ACTIVE, state.muted, state.outputMuted)
        }

        val store = ViewModelStore()
        val activity = ActivityScenario.launch(ComponentActivity::class.java)
        var stage = "catalog"

        try {
            instrumentation.runOnMainSync { store.put("voice-interruption", model) }
            activity.onActivity { it.setContent { MaterialTheme { VoiceScreen(viewModel = model) } } }
            await(20_000) { !model.state.value.loading }
            val live =
                model.state.value.models
                    .acceptanceLiveModel()
            assertTrue(live.appTransports?.preferred in setOf("websocket", "webrtc"))
            stage = "connect"
            instrumentation.runOnMainSync {
                model.selectAcceptanceLive(live)
                model.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            }
            await(30_000) { model.sessionState.value.connection == VoiceConnectionState.ACTIVE }

            val sessionId = checkNotNull(model.sessionState.value.sessionId)
            val capture = fixture.audio.inputStarted

            if (spoken.captureSyntheticRtc) {
                stage = "await_synthetic_capture"
                await(5_000) {
                    spoken.diagnosticSnapshot().getLong("rtcCaptureCallbacks") > 0 &&
                        spoken.syntheticInputState.latestTrack.enabled == true &&
                        !model.sessionState.value.muted
                }

                val ready = spoken.diagnosticSnapshot()

                assertTrue(ready.getLong("callbackInstalledAtElapsedMs") > 0)
                assertTrue(ready.getLong("firstRtcCallbackAtElapsedMs") >= ready.getLong("callbackInstalledAtElapsedMs"))
            }
            spoken.arm()
            runBlocking {
                fixture.runtime.sendText("Please count slowly from one to thirty, saying each number in words.")
            }
            stage = "await_injection"
            await(30_000) { spoken.injectedAtMs > 0 }
            stage = "await_stop_transcript"
            await(20_000) {
                model.sessionState.value.captions
                    .any { it.speaker == "user" && it.text.contains("stop", ignoreCase = true) }
            }
            stage = "await_quiet"
            // GPT-Live sends a continuous audio stream, including silence; natural barge-in
            // does not require the GAIA clear event used by output controls and End Call.
            await(15_000) {
                SystemClock.elapsedRealtime() - spoken.injectedAtMs >= 5_000 &&
                    spoken.lastSpeechOutputAtMs > spoken.injectedAtMs &&
                    SystemClock.elapsedRealtime() - spoken.lastSpeechOutputAtMs >= 1_500
            }
            stage = "verify_continuity"

            val interruptionToQuietMs = spoken.lastSpeechOutputAtMs - spoken.injectedAtMs

            assertTrue("Assistant must yield within the bounded spoken-input window", interruptionToQuietMs < 10_000)
            assertEquals(VoiceConnectionState.ACTIVE, model.sessionState.value.connection)
            assertEquals(capture, fixture.audio.inputStarted)
            assertEquals(1, fixture.connection.socketStarts["/live"]?.get())
            assertTrue(fixture.audio.maxQueuedSamples.get() <= 24_000)

            val captions =
                model.sessionState.value.captions
                    .associateBy { it.id }
            runBlocking { fixture.runtime.sendText("Please say: the call is still ready.") }
            stage = "await_followup"
            await(25_000) {
                model.sessionState.value.captions
                    .any { caption ->
                        val before = captions[caption.id]
                        caption.speaker == "assistant" &&
                            caption.text.contains("ready", ignoreCase = true) &&
                            before?.text?.contains("ready", ignoreCase = true) != true &&
                            (before == null || caption.revision > before.revision)
                    }
            }
            stage = "terminate"

            fixture.runtime.stop()
            await(15_000) { model.sessionState.value.connection == VoiceConnectionState.IDLE }
            await(20_000) { runBlocking { fixture.voices.session(sessionId) }.status == "closed" }
            stage = "report"
            runBlocking {
                fixture.report(
                    checkNotNull(bridge),
                    JSONObject()
                        .put("status", "passed")
                        .put("sessionId", sessionId)
                        .put("spokenInterruption", true)
                        .put("interruptionToQuietMs", interruptionToQuietMs)
                        .put("playbackClearEvents", fixture.audio.playbackClears.get())
                        .put("liveSocketConnections", fixture.connection.socketStarts["/live"]?.get())
                        .put("maxQueuedSamples", fixture.audio.maxQueuedSamples.get())
                        .put("physicalMicrophoneQualified", false)
                        .put("physicalAudibilityQualified", false),
                )
            }
        } catch (error: Throwable) {
            runCatching {
                runBlocking {
                    fixture.report(
                        checkNotNull(bridge),
                        JSONObject()
                            .put("status", "failed")
                            .put("failureStage", stage)
                            .put("failureClass", error.javaClass.simpleName)
                            .put("diagnostics", spoken.diagnosticSnapshot()),
                    )
                }
            }.exceptionOrNull()?.let(error::addSuppressed)
            throw AssertionError("Spoken interruption fixture: ${spoken.diagnostics()}", error)
        } finally {
            activity.close()
            instrumentation.runOnMainSync { store.clear() }
            runBlocking { fixture.close() }
        }
    }

    private fun await(
        timeoutMs: Long,
        condition: () -> Boolean,
    ) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs

        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) { "Spoken interruption condition timed out" }
            SystemClock.sleep(50)
        }
    }
}
