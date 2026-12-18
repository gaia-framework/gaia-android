package com.gaiaframework.gaia

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.voice.LiveVoicePanel
import com.gaiaframework.gaia.feature.voice.VoiceScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Paid acceptance is opt-in and requires the disposable, budgeted host bridge. */
@RunWith(AndroidJUnit4::class)
class NativeVoiceLiveAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun catalogCallRecordingAndPrivateReplay() {
        val bridge = InstrumentationRegistry.getArguments().getString("nativeVoiceBridge")
        assumeTrue("Explicit disposable backend is required", bridge != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        grantAcceptanceMicrophone()
        val fixture = runBlocking { NativeVoiceLiveFixture.create(context, checkNotNull(bridge)) }
        val rtc = runBlocking { fixture.voices.models() }.acceptanceLiveModel().appTransports?.preferred == "webrtc"

        if (rtc) {
            NativeVoiceRtcJourney(compose, fixture).run(checkNotNull(bridge))
            return
        }

        val visual = InstrumentationRegistry.getArguments().getString("nativeVoiceVision") == "true"
        val approval =
            if (InstrumentationRegistry.getArguments().getString("nativeVoiceApproval") ==
                "true"
            ) {
                NativeVoiceApprovalJourney(compose, fixture)
            } else {
                null
            }
        val picker = NativeVoiceImagePickerFixture(context, listOf("LANTERN-926", "ORCHID-417"))
        var visualResultMs: Double? = null
        val model = fixture.viewModel
        val store = ViewModelStore()
        val inline = NativeVoiceInlinePresentation.createIfRequested(context, checkNotNull(bridge), fixture, compose, store)
        var reloaded by mutableStateOf<VoiceSessionState?>(null)

        try {
            instrumentation.runOnMainSync { store.put("voice-acceptance", model) }
            compose.setContent {
                MaterialTheme {
                    ApplyVoiceAcceptanceWindowPolicy()
                    val review by fixture.presentedReview.collectAsStateWithLifecycle()
                    CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                        if (reloaded == null) {
                            if (inline != null) inline.render() else VoiceScreen(viewModel = model)
                        } else {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                LiveVoicePanel(checkNotNull(reloaded), review, model::onVoiceControl, fixture.reviewAction)
                            }
                        }
                    }
                }
            }

            compose.waitUntil(20_000) { !model.state.value.loading }
            approval?.prepare(checkNotNull(bridge))

            assertEquals(null, model.state.value.error)

            val live =
                model.state.value.models
                    .acceptanceLiveModel()
            if (inline == null) compose.chooseLiveModel(model, live)
            if (inline == null) assertEquals(live.providerModel, model.state.value.selectedModel)

            assertEquals(
                "openai/gpt-6-astra",
                runBlocking {
                    fixture.settings.settings
                        .first()
                        .model
                },
            )
            if (inline != null) inline.start(live) else compose.onNodeWithText("Start voice call").performScrollTo().performClick()

            val started = System.nanoTime()

            wait(fixture, 30_000) { it.connection == VoiceConnectionState.ACTIVE }

            val startupMs = (System.nanoTime() - started) / 1_000_000.0

            assertFalse(model.sessionState.value.recordingActive)
            assertTrue(model.sessionState.value.recordingAllowed)

            wait(fixture) { it.durationSeconds >= 2 }

            compose.onNodeWithContentDescription("Record full call").performScrollTo().performClick()

            wait(fixture) { it.recordingActive }
            val previewSpeakers = mutableSetOf<String>()
            wait(fixture) { state ->
                state.captionPreviews.forEach { preview -> previewSpeakers.add(preview.speaker) }
                state.durationSeconds >= 14
            }
            if (InstrumentationRegistry.getArguments().getString("nativeVoicePreviews") == "true") {
                assertEquals(setOf("user", "assistant"), previewSpeakers)
            }

            compose.onNodeWithContentDescription("Record full call").performScrollTo().performClick()

            wait(fixture) { !it.recordingActive }

            compose.onNodeWithContentDescription("Mute mic").revealVoiceControl(compose).performClick()

            wait(fixture) { it.muted && it.durationSeconds >= 20 }

            if (visual) {
                val visualStart = System.nanoTime()
                NativeVoiceTwoImageJourney(compose, fixture).verify()
                visualResultMs = (System.nanoTime() - visualStart) / 1_000_000.0
            }
            approval?.approveThenLeavePending()

            compose.onNodeWithText("End call").revealVoiceControl(compose).performClick()

            wait(fixture) { it.connection == VoiceConnectionState.IDLE }
            val remainingPreviews = model.sessionState.value.captionPreviews
            assertTrue(remainingPreviews.isEmpty())
            approval?.rejectAfterEnd()

            val sessionId = checkNotNull(model.sessionState.value.sessionId)
            val saved =
                runBlocking {
                    withTimeout(20_000) {
                        var snapshot = fixture.voices.session(sessionId)

                        while (snapshot.status != "closed") {
                            delay(150)
                            snapshot = fixture.voices.session(sessionId)
                        }
                        snapshot
                    }
                }
            val recordings =
                runBlocking {
                    withTimeout(20_000) {
                        var segments = fixture.voices.recordings(sessionId)

                        while (segments.any { it.status == "finalizing" }) {
                            delay(150)
                            segments = fixture.voices.recordings(sessionId)
                        }
                        segments
                    }
                }
            assertEquals("closed", saved.status)

            val calls = runBlocking { fixture.voices.sessions(saved.conversationId) }

            assertTrue(calls.sessions.any { it.sessionId == sessionId && it.conversationId == saved.conversationId })
            assertTrue(saved.captions.any { it.speaker == "user" })
            assertTrue(saved.captions.any { it.speaker == "assistant" })
            assertTrue(recordings.any { it.kind == "assistant" && it.status == "available" })
            assertTrue(recordings.any { it.kind == "full_call" && it.status == "available" })
            assertTrue(recordings.filter { it.kind == "full_call" }.all { it.startMs >= 1_800 })

            val energies = longArrayOf(0, 0)
            runBlocking {
                recordings.filter { it.mediaId != null }.forEach { segment ->
                    val media = fixture.media.media(checkNotNull(segment.mediaId))
                    val wav =
                        withContext(Dispatchers.IO) {
                            fixture.connection.bare.newCall(Request.Builder().url(checkNotNull(media.previewUrl)).build()).execute().use {
                                check(it.isSuccessful)
                                it.body.bytes()
                            }
                        }
                    assertEquals("RIFF", String(wav, 0, 4))

                    val buffer = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
                    val channels = if (segment.kind == "full_call") 2 else 1

                    assertEquals(channels, buffer.getShort(22).toInt())
                    assertEquals(24_000, buffer.getInt(24))

                    if (channels == 2) {
                        for (offset in 44 until wav.size - 3 step 4) {
                            if (buffer.getShort(offset) != 0.toShort()) energies[0]++
                            if (buffer.getShort(offset + 2) != 0.toShort()) energies[1]++
                        }
                    }
                }
            }

            assertTrue("Both recorded tracks contain distinct non-silent audio", energies.all { it > 0 })
            assertTrue(fixture.audio.outputBytes.get() > 48_000)
            assertTrue(fixture.audio.lastPosition.playedSamples > 24_000)
            assertTrue(fixture.audio.maxQueuedSamples.get() <= 24_000)
            assertTrue(fixture.audio.mutedCaptureBytes.get() > 0)
            assertEquals(0L, fixture.audio.nonzeroCaptureBytes.get())

            compose.runOnIdle {
                reloaded = model.sessionState.value.copy(captions = saved.captions, recordings = recordings)
            }
            compose
                .onAllNodesWithContentDescription("Play Full call segment", substring = true)
                .onFirst()
                .performScrollTo()
                .performClick()

            compose.waitUntil(10_000) { fixture.presentedReview.value.playbackUrl != null }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("Stop playback", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose
                .onNodeWithText("Stop playback", useUnmergedTree = true)
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()

            compose.onNodeWithText("Play all full call").performScrollTo().performClick()

            compose.waitUntil(10_000) { fixture.presentedReview.value.playbackUrl != null }

            val firstPlaylistRevision = fixture.presentedReview.value.playbackRevision

            compose.waitUntil(12_000) {
                fixture.presentedReview.value.playbackRevision > firstPlaylistRevision && fixture.presentedReview.value.playbackUrl != null
            }

            compose.onNodeWithText("Stop playback", useUnmergedTree = true).performScrollTo().performClick()
            compose.onNodeWithText("Export full call").performScrollTo().performClick()

            compose.waitUntil(20_000) { picker.exportFile.length() > 44 && !fixture.presentedReview.value.exporting }

            assertEquals(null, fixture.presentedReview.value.error)

            var exportedWavs = 0
            java.util.zip.ZipInputStream(picker.exportFile.inputStream()).use { zip ->
                val buffer = ByteArray(65_536)

                while (true) {
                    val entry = zip.nextEntry ?: break

                    if (entry.name.startsWith("audio/")) exportedWavs++
                    while (zip.read(buffer) >= 0) { /* Read through the ZIP CRC using bounded memory. */ }
                    zip.closeEntry()
                }
            }

            assertEquals(recordings.count { it.kind == "full_call" && it.mediaId != null }, exportedWavs)
            runBlocking {
                fixture.report(
                    checkNotNull(bridge),
                    JSONObject()
                        .put("status", "passed")
                        .put("presentation", if (inline != null) "conversation" else "standalone")
                        .put("model", live.providerModel)
                        .put("voice", model.state.value.selectedVoice)
                        .put("startupMs", startupMs)
                        .put(
                            "outputBytes",
                            fixture.audio.outputBytes.get(),
                        ).put("nativePlayedSamples", fixture.audio.lastPosition.playedSamples)
                        .put(
                            "maxQueuedSamples",
                            fixture.audio.maxQueuedSamples.get(),
                        ).put("mutedCaptureBytes", fixture.audio.mutedCaptureBytes.get())
                        .put("captionEntries", saved.captions.size)
                        .put("recordingSegments", recordings.size)
                        .put("stereoInputNonzeroSamples", energies[0])
                        .put("stereoOutputNonzeroSamples", energies[1])
                        .put("replayAfterReload", true)
                        .put("collectionReplay", "two sequential full-call segments")
                        .put("exportBytes", picker.exportFile.length())
                        .put("exportWavs", exportedWavs)
                        .put("exportPicker", "deterministic URI; real domain/Retrofit/ContentResolver write and ZIP CRC validation")
                        .put("visualResultMs", visualResultMs)
                        .put("distinctImageCaptions", if (visual) 2 else 0)
                        .put("approvalTasks", approval?.expectedTasks ?: 0)
                        .put("clarificationRunResumed", approval?.clarificationRunResumed == true)
                        .put("recoveredPendingApproval", approval?.recoveredPendingApproval == true)
                        .put("staleConsentRejected", approval?.interactionMatrix == true)
                        .put("correctedArgumentsApproved", approval?.interactionMatrix == true)
                        .put("concurrentTaskPreserved", approval?.interactionMatrix == true)
                        .put(
                            "imagePicker",
                            if (visual) "deterministic OS result; real FileProvider read, composer and upload" else "not exercised",
                        ).put("foregroundService", "separate acceptance required"),
                )
            }
        } catch (error: Throwable) {
            throw AssertionError("Voice control diagnostics: ${fixture.diagnostics}; playback=${fixture.audio.playbackDiagnostic()}", error)
        } finally {
            instrumentation.runOnMainSync { store.clear() }
            inline?.close()
            runBlocking { fixture.close() }
            picker.close()
        }
    }

    private fun wait(
        fixture: NativeVoiceLiveFixture,
        timeout: Long = 30_000,
        condition: (VoiceSessionState) -> Boolean,
    ) {
        compose.waitUntil(timeout) {
            val state = fixture.viewModel.sessionState.value

            check(state.connection != VoiceConnectionState.FAILED) { state.error ?: "Native voice failed" }
            condition(state)
        }
    }
}
