package com.gaiaframework.gaia

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.feature.voice.VoiceScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Paid test. Use a disposable emulator with a synthetic rear camera and a spoken question that omits the expected answer. */
class NativeVoiceCameraAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun spokenReplyIdentifiesTheSharedScene() {
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString("nativeVoiceBridge")
        val marker = arguments.getString("nativeVoiceCameraMarker")
        assumeTrue(bridge != null && !marker.isNullOrBlank() && Build.HARDWARE.startsWith("ranchu"))
        require(arguments.getString("nativeVoiceInterruption") == "true")
        val instrument = InstrumentationRegistry.getInstrumentation()
        grantAcceptanceMicrophone()
        grantAcceptancePermission(Manifest.permission.CAMERA)
        val fixture = runBlocking { NativeVoiceLiveFixture.create(instrument.targetContext, checkNotNull(bridge)) }
        val store = ViewModelStore()

        try {
            val model = fixture.viewModel
            instrument.runOnMainSync { store.put("voice-camera", model) }
            compose.setContent {
                GaiaTheme {
                    ApplyVoiceAcceptanceWindowPolicy()
                    VoiceScreen(viewModel = model)
                }
            }
            compose.waitUntil(20_000) { !model.state.value.loading }
            val live =
                model.state.value.models
                    .acceptanceLiveModel()
            check(live.continuousVideo && live.appTransports?.preferred == "websocket")
            compose.chooseLiveModel(model, live)
            compose.onNodeWithText("Start voice call").performScrollTo().performClick()
            compose.waitUntil(30_000) { model.sessionState.value.connection == VoiceConnectionState.ACTIVE }
            assertEquals(0L, fixture.videoFramesSent)
            compose.onNodeWithContentDescription("Share camera").assertIsDisplayed().performClick()
            compose.onNodeWithText("Rear camera").performScrollTo().performClick()
            compose.onNodeWithText("Share camera").performClick()
            compose.waitUntil(20_000) { fixture.videoFramesSent >= 2 }
            compose.onNodeWithContentDescription("Camera preview").assertIsDisplayed()
            askAboutCamera(fixture, checkNotNull(bridge), checkNotNull(marker))
            compose.onNodeWithContentDescription("Stop sharing camera").performClick()
            compose.onNodeWithContentDescription("Camera preview").assertDoesNotExist()
            val stopped = fixture.videoFramesSent
            val stoppedAt = model.sessionState.value.durationSeconds
            compose.waitUntil(6_000) { model.sessionState.value.durationSeconds >= stoppedAt + 2 }
            assertEquals(stopped, fixture.videoFramesSent)
            val sessionId = checkNotNull(model.sessionState.value.sessionId)
            compose.onNodeWithText("End call").revealVoiceControl(compose).performClick()
            compose.waitUntil(15_000) { model.sessionState.value.connection == VoiceConnectionState.IDLE }
            verifySavedAnswer(fixture, sessionId, marker)
        } finally {
            instrument.runOnMainSync { store.clear() }
            runBlocking { fixture.close() }
        }
    }

    private fun askAboutCamera(
        fixture: NativeVoiceLiveFixture,
        bridge: String,
        marker: String,
    ) {
        val question =
            fixture.connection.bare.newCall(Request.Builder().url("$bridge/pcm").build()).execute().use {
                check(it.isSuccessful)
                it.body.bytes()
            }
        val state = fixture.viewModel.sessionState
        val before = state.value.captions.mapTo(mutableSetOf()) { it.id }
        val audio = fixture.audio.outputBytes.get()
        checkNotNull(fixture.spokenInterruption).startSocketTurn(question)
        // GPT Live may leave the visible transcript partial until the call closes.
        compose.waitUntil(40_000) {
            val replies = state.value.captions.filterNot { it.id in before }
            replies.any { it.speaker == "assistant" && it.text.contains(marker, ignoreCase = true) } &&
                fixture.audio.outputBytes.get() > audio
        }
        assertTrue(state.value.videoConnection != null)
    }

    private fun verifySavedAnswer(
        fixture: NativeVoiceLiveFixture,
        sessionId: String,
        marker: String,
    ) {
        val saved =
            runBlocking {
                withTimeout(20_000) {
                    var snapshot = fixture.voices.session(sessionId)
                    while (snapshot.status != "closed") {
                        delay(250)
                        snapshot = fixture.voices.session(sessionId)
                    }
                    snapshot.captions
                }
            }
        assertTrue(saved.any { it.speaker == "user" })
        assertTrue(saved.any { it.speaker == "assistant" && it.text.contains(marker, ignoreCase = true) })
    }
}
