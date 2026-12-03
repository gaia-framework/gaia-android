package com.gaiaframework.gaia

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.feature.voice.VoiceScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** Official RTC capture/output with native Activity controls; no WebSocket audio fallback. */
internal class NativeVoiceRtcJourney(
    private val compose: ComposeContentTestRule,
    private val fixture: NativeVoiceLiveFixture,
) {
    fun run(bridge: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val model = fixture.viewModel
        val store = ViewModelStore()
        val inline = NativeVoiceInlinePresentation.createIfRequested(instrumentation.targetContext, bridge, fixture, compose, store)
        val visual = InstrumentationRegistry.getArguments().getString("nativeVoiceVision") == "true"
        val picker = NativeVoiceImagePickerFixture(instrumentation.targetContext, listOf("LANTERN-926", "ORCHID-417"))
        val approval = NativeVoiceApprovalJourney(compose, fixture)
        val hasApproval = InstrumentationRegistry.getArguments().getString("nativeVoiceApproval") == "true"

        try {
            instrumentation.runOnMainSync { store.put("rtc-acceptance", model) }
            compose.setContent {
                MaterialTheme {
                    ApplyVoiceAcceptanceWindowPolicy()
                    CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                        if (inline != null) inline.render() else VoiceScreen(viewModel = model)
                    }
                }
            }

            compose.waitUntil(20_000) { !model.state.value.loading }

            val live =
                model.state.value.models
                    .single { it.isLive }
            assertEquals("webrtc", live.appTransports?.preferred)
            assertEquals(false, live.appTransports?.websocketFallbackEnabled)

            if (hasApproval) approval.prepare(bridge)
            if (inline != null) {
                inline.start(live)
            } else {
                compose.onNodeWithText(live.displayName).performScrollTo().performClick()
                compose.onNodeWithText("  Start voice call").performScrollTo().performClick()
            }

            val started = System.nanoTime()

            compose.waitUntil(35_000) {
                check(model.sessionState.value.connection != VoiceConnectionState.FAILED) { fixture.diagnostics.toString() }
                model.sessionState.value.connection == VoiceConnectionState.ACTIVE
            }

            val startupMs = (System.nanoTime() - started) / 1_000_000.0

            assertEquals(0L, fixture.audio.inputStarted)
            assertTrue(!model.sessionState.value.recordingActive)

            compose.onNodeWithContentDescription("Mute mic").revealVoiceControl(compose).performClick()

            compose.waitUntil(5_000) { model.sessionState.value.muted }

            compose.onNodeWithContentDescription("Record full call").performScrollTo().performClick()

            compose.waitUntil(10_000) { model.sessionState.value.recordingActive }

            if (visual) NativeVoiceTwoImageJourney(compose, fixture).verify()
            if (hasApproval) approval.approveThenLeavePending()
            if (!visual && !hasApproval) verifyOutput()

            val sessionId = checkNotNull(model.sessionState.value.sessionId)

            compose.onNodeWithText("End call").revealVoiceControl(compose).performClick()

            compose.waitUntil(10_000) { model.sessionState.value.connection == VoiceConnectionState.IDLE }

            if (hasApproval) approval.rejectAfterEnd()

            val recordings =
                runBlocking {
                    withTimeout(25_000) {
                        var saved = fixture.voices.recordings(sessionId)

                        while (saved.isEmpty() || saved.any { it.status == "finalizing" }) {
                            delay(250)
                            saved = fixture.voices.recordings(sessionId)
                        }
                        saved
                    }
                }
            assertTrue(recordings.any { it.kind == "full_call" && it.mediaId != null })
            // Wait for the production read model, independently of the direct repository read above.

            compose.waitUntil(10_000) {
                model.sessionState.value.recordings.any {
                    it.kind == "full_call" && it.mediaId != null && it.status in setOf("available", "partial")
                }
            }

            val exportedSegments = NativeVoiceRtcReplayJourney(compose, fixture, picker).verify(sessionId)

            assertEquals(0L, fixture.audio.inputStarted)
            runBlocking {
                fixture.report(
                    bridge,
                    JSONObject()
                        .put("status", "passed")
                        .put("appTransport", "webrtc")
                        .put("presentation", if (inline != null) "conversation" else "standalone")
                        .put("fallbackPermitted", false)
                        .put("startupMs", startupMs)
                        .put("approvalTasks", if (hasApproval) approval.expectedTasks else 0)
                        .put("clarificationRunResumed", hasApproval && approval.clarificationRunResumed)
                        .put("concurrentHeldApproval", approval.concurrentHoldEvidence ?: JSONObject.NULL)
                        .put("recoveredPendingApproval", hasApproval && approval.recoveredPendingApproval)
                        .put("staleConsentRejected", approval.interactionMatrix)
                        .put("correctedArgumentsApproved", approval.interactionMatrix)
                        .put("concurrentTaskPreserved", approval.interactionMatrix)
                        .put("distinctImageCaptions", if (visual) 2 else 0)
                        .put("recordingSegments", recordings.size)
                        .put("originalRecordingReplay", true)
                        .put("collectionPlaybackCompleted", true)
                        .put("replayCancellation", true)
                        .put("persistedSessionHistory", true)
                        .put("exportedFullCallSegments", exportedSegments)
                        .put("exportArchiveCrcVerified", true)
                        .put("microphone", "official SDK; muted after readiness; physical audibility not established"),
                )
            }
        } catch (error: Throwable) {
            val review = fixture.presentedReview.value
            throw AssertionError(
                "RTC native diagnostics: ${fixture.diagnostics}; " +
                    "replayActive=${review.playbackActive}; replayError=${review.error}",
                error,
            )
        } finally {
            instrumentation.runOnMainSync { store.clear() }
            inline?.close()
            runBlocking { fixture.close() }
            picker.close()
        }
    }

    private fun verifyOutput() {
        val model = fixture.viewModel
        val previous = model.sessionState.value.captions.size

        compose.onNodeWithText("Type to GAIA").performScrollTo().performTextInput(
            "Please say one short sentence: hello from GAIA, this is a voice quality check.",
        )
        compose.onNode(hasContentDescription("Send") and isEnabled()).performScrollTo().performClick()

        compose.waitUntil(30_000) {
            model.sessionState.value.captions
                .drop(previous)
                .any { it.speaker == "assistant" && it.text.isNotBlank() }
        }
        // Leave a bounded listening window; captions alone do not prove the final word played.
        runBlocking { delay(10_000) }
    }
}
