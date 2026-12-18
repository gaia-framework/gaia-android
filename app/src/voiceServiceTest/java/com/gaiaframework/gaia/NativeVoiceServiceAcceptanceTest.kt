package com.gaiaframework.gaia

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.realtime.VoiceRuntime
import com.gaiaframework.gaia.core.realtime.VoiceSessionController
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Android service/notification/background lifecycle; isolated authenticated runtime and synthetic caller. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class NativeVoiceServiceAcceptanceTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @BindValue lateinit var runtime: VoiceRuntime

    @Test
    fun foregroundCallSurvivesBackgroundAndEndsFromNotification() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bridge = checkNotNull(InstrumentationRegistry.getArguments().getString("nativeVoiceBridge"))
        val context = instrumentation.targetContext
        grantAcceptanceMicrophone()

        if (Build.VERSION.SDK_INT >= 33) grantAcceptancePermission(Manifest.permission.POST_NOTIFICATIONS)

        val fixture = runBlocking { NativeVoiceLiveFixture.create(context, bridge) }
        val live = runBlocking { fixture.voices.models().acceptanceLiveModel() }
        val rtc = live.appTransports?.preferred == "webrtc"

        if (rtc) assertEquals(false, live.appTransports?.websocketFallbackEnabled)
        runtime = fixture.runtime
        hilt.inject()

        val controller = VoiceSessionController(context, runtime)
        val notifications = context.getSystemService(NotificationManager::class.java)
        val started = System.nanoTime()

        fun waitFor(predicate: () -> Boolean) =
            runBlocking {
                withTimeout(20_000) { while (!predicate()) delay(50) }
            }
        try {
            compose.setContent { Text("GAIA foreground voice acceptance") }
            compose.waitForIdle()
            controller.start(
                VoiceSessionConfiguration(
                    provider = live.provider,
                    mode = VoiceSessionMode.Call,
                    model = live.providerModel,
                    voice = live.defaultVoice,
                    runtime = "live",
                    catalogModelId = live.id,
                    toolNames = emptyList(),
                    voiceInstructions = "Give a brief friendly response.",
                ),
            )
            waitFor { runtime.state.value.connection == VoiceConnectionState.ACTIVE }

            val startupMs = (System.nanoTime() - started) / 1_000_000.0
            val sessionId = checkNotNull(runtime.state.value.sessionId)
            waitFor { notifications.activeNotifications.any { it.id == 7401 } }
            controller.setMuted(true)
            waitFor { runtime.state.value.muted }
            controller.setRecording(true)
            waitFor { runtime.state.value.recordingActive }
            val rtcBefore = if (rtc) NativeVoiceServiceRtcObservation.awaitPlaying(fixture, sessionId) else null

            if (!rtc) waitFor { fixture.audio.lastPosition.playedSamples > 24_000 }

            val beforeBackground = fixture.audio.mutedCaptureBytes.get()
            UiDevice.getInstance(instrumentation).pressHome()
            runBlocking { delay(3_000) }

            assertEquals(VoiceConnectionState.ACTIVE, runtime.state.value.connection)

            if (rtc) {
                assertEquals(0L, fixture.audio.inputStarted)
                NativeVoiceServiceRtcObservation.assertAdvanced(fixture, sessionId, checkNotNull(rtcBefore))
            } else {
                assertTrue(fixture.audio.mutedCaptureBytes.get() > beforeBackground)
                assertEquals(0L, fixture.audio.nonzeroCaptureBytes.get())
            }

            val notification = notifications.activeNotifications.single { it.id == 7401 }.notification
            notification.actions
                .single { it.title.toString() == "End" }
                .actionIntent
                .send()
            waitFor { runtime.state.value.connection == VoiceConnectionState.IDLE }
            waitFor { notifications.activeNotifications.none { it.id == 7401 } }
            val recordings =
                runBlocking {
                    withTimeout(20_000) {
                        var saved = fixture.voices.recordings(sessionId)

                        while (saved.size < 2 || saved.any { it.mediaId == null || it.status != "available" }) {
                            delay(100)
                            saved = fixture.voices.recordings(sessionId)
                        }
                        saved
                    }
                }
            assertTrue(recordings.any { it.kind == "assistant" })
            assertTrue(recordings.any { it.kind == "full_call" })
            assertEquals("closed", runBlocking { fixture.voices.session(sessionId).status })
            runBlocking {
                fixture.report(
                    bridge,
                    JSONObject()
                        .put("status", "passed")
                        .put("model", live.providerModel)
                        .put("voice", live.defaultVoice)
                        .put("startupMs", startupMs)
                        .put("foregroundService", "production MicrophoneSessionService and VoiceSessionController")
                        .put("backgroundMs", 3_000)
                        .put("backgroundCapture", true)
                        .put("notificationEnd", true)
                        .put(
                            "outputBytes",
                            fixture.audio.outputBytes.get(),
                        ).put("nativePlayedSamples", fixture.audio.lastPosition.playedSamples)
                        .put("recordingSegments", recordings.size)
                        .put("appTransport", if (rtc) "webrtc" else "websocket")
                        .put("physicalAudibilityEstablished", false)
                        .put(
                            "microphone",
                            if (rtc) "official SDK; muted after readiness" else "real AudioRecord locally muted; synthetic upstream PCM",
                        ).put("dependencyInjection", "Hilt per-test binding of isolated authenticated production VoiceRuntime"),
                )
            }
        } finally {
            controller.stop()
            runBlocking { fixture.close() }
        }
    }
}
