package com.gaiaframework.gaia

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.feature.voice.VoiceAction
import com.gaiaframework.gaia.feature.voice.VoiceScreen
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/** Opt-in, disposable managed RTC acceptance. The host verifies the selected work and transcribes SDK audio. */
class NativeVoiceRtcLookupTest {
    @get:Rule val compose = createComposeRule()
    private val args get() = InstrumentationRegistry.getArguments()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val fresh get() = args.getString("nativeVoiceFreshLookup") == "true"

    @Test
    fun spokenLookupAndRecoveryKeepTheSameCallWithoutSocketAudio() {
        val bridge = args.getString("nativeVoiceRtcLookupBridge")
        assumeTrue("Explicit isolated lookup fixture required", bridge != null)
        val host = checkNotNull(bridge)
        grantAcceptanceMicrophone()
        val fixture = runBlocking { NativeVoiceLiveFixture.create(instrumentation.targetContext, host, listOf("find_work")) }
        val store = ViewModelStore()

        try {
            val spoken = checkNotNull(fixture.spokenInterruption)
            check(spoken.captureSyntheticRtc)
            val model = fixture.viewModel
            instrumentation.runOnMainSync { store.put("lookup", model) }
            compose.setContent {
                GaiaTheme(darkTheme = args.getString("gaiaDark") == "true") {
                    ApplyVoiceAcceptanceWindowPolicy()
                    Surface(Modifier.fillMaxSize()) { VoiceScreen(viewModel = model) }
                }
            }
            connect(fixture, host)
            verifyLookup(fixture, spoken)
            verifyRecovery(fixture, spoken)
            compose.onNodeWithText("End call").revealVoiceControl(compose).performClick()
            compose.waitUntil(12_000) { model.sessionState.value.connection == VoiceConnectionState.IDLE }
            assertEquals(0L, fixture.audio.inputStarted)
            assertEquals(0L, fixture.audio.outputBytes.get())
        } finally {
            instrumentation.runOnMainSync { store.clear() }
            runBlocking { fixture.close() }
        }
    }

    private fun connect(
        fixture: NativeVoiceLiveFixture,
        host: String,
    ) {
        val model = fixture.viewModel
        compose.waitUntil(30_000) { !model.state.value.loading }
        val selected =
            model.state.value.models
                .acceptanceLiveModel()
        assertEquals("webrtc", selected.appTransports?.preferred)
        assertEquals(false, selected.appTransports?.websocketFallbackEnabled)
        val work = if (fresh) "work?fresh=true" else "work"
        val request = Request.Builder().url("$host/$work").build()
        val conversation =
            fixture.connection.bare.newCall(request).execute().use {
                check(it.isSuccessful)
                UUID.fromString(it.body.string().trim()).toString()
            }
        compose.chooseLiveModel(model, selected)
        compose.runOnIdle { model.onAction(VoiceAction.ConversationChanged(conversation)) }
        capture("setup")
        compose.onNodeWithText("Start voice call").performScrollTo().performClick()
        compose.waitUntil(40_000) {
            check(model.sessionState.value.connection != VoiceConnectionState.FAILED)
            model.sessionState.value.connection == VoiceConnectionState.ACTIVE
        }
        assertTrue(model.sessionState.value.live)
    }

    private fun verifyLookup(
        fixture: NativeVoiceLiveFixture,
        spoken: NativeVoiceSpokenInterruption,
    ) {
        compose.waitUntil(12_000) {
            spoken.diagnosticSnapshot().getLong("rtcCaptureCallbacks") > 0 && spoken.syntheticInputState.latestTrack.enabled == true
        }
        spoken.startUserTurn()
        compose.waitUntil(90_000) {
            val call = fixture.viewModel.sessionState.value
            call.captions.any { it.speaker == "assistant" && isLookupResponse(it.text) } &&
                spoken.lastSpeechOutputAtMs > spoken.injectedAtMs &&
                SystemClock.elapsedRealtime() - spoken.lastSpeechOutputAtMs > 2_500
        }
        assertEquals(0, spoken.diagnosticSnapshot().getInt("remainingSourceBytes"))
        capture("lookup")
    }

    private fun isLookupResponse(text: String): Boolean = if (fresh) text.isNotBlank() else text.contains("confirm", ignoreCase = true)

    private fun verifyRecovery(
        fixture: NativeVoiceLiveFixture,
        spoken: NativeVoiceSpokenInterruption,
    ) {
        val state = fixture.viewModel.sessionState
        val original = checkNotNull(state.value.sessionId)
        val generation = NativeVoiceRtcAudioProbe.resultGeneration.get()
        val previous = spoken.lastSpeechOutputAtMs
        fixture.disconnectOwnedLiveSocket()
        compose.waitUntil(45_000) {
            NativeVoiceRtcAudioProbe.resultGeneration.get() > generation && state.value.connection == VoiceConnectionState.ACTIVE
        }
        assertEquals(original, state.value.sessionId)
        runBlocking { fixture.runtime.sendText("Say only the words green valley.") }
        compose.waitUntil(40_000) {
            spoken.lastSpeechOutputAtMs > previous &&
                SystemClock.elapsedRealtime() - spoken.lastSpeechOutputAtMs > 1_500 &&
                state.value.captions.any { it.speaker == "assistant" && it.text.contains("valley", ignoreCase = true) }
        }
        assertTrue(state.value.captions.none { "<say>" in it.text || "</say>" in it.text })
        capture("recovered")
    }

    private fun capture(label: String) {
        if (args.getString("gaiaActivityScreenshots") != "true") return
        compose.waitForIdle()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        instrumentation.targetContext.cacheDir.resolve("rtc-lookup-$label.png").outputStream().use {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
