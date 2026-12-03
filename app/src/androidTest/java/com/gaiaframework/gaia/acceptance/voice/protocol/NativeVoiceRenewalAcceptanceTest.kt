package com.gaiaframework.gaia

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiScrollable
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import com.gaiaframework.gaia.core.domain.features.UserEventCursorStore
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.UserEventCursor
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.network.auth.WebSocketRenewalApi
import com.gaiaframework.gaia.core.realtime.SocketAuthorizationFactory
import com.gaiaframework.gaia.core.realtime.UserEventSocket
import com.gaiaframework.gaia.feature.voice.VoiceAction
import com.gaiaframework.gaia.feature.voice.VoiceScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.Instant

/** Actual native capture/playback and rendered Compose, using an isolated refreshable OAuth session. */
class NativeVoiceRenewalAcceptanceTest {
    @Test fun twoExpirationsPreserveCallAndRecording() {
        val bridge = InstrumentationRegistry.getArguments().getString("nativeVoiceBridge")
        assumeTrue("Explicit disposable backend is required", bridge != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        grantAcceptanceMicrophone()
        val fixture = runBlocking { NativeVoiceLiveFixture.create(context, checkNotNull(bridge)) }
        val connection = fixture.connection
        val cursor =
            object : UserEventCursorStore {
                private var value = UserEventCursor()

                override suspend fun read() = value

                override suspend fun update(cursor: UserEventCursor) {
                    value = cursor
                }
            }
        val events =
            UserEventSocket(
                connection.configuration,
                connection.sessions,
                cursor,
                connection.json,
                SocketAuthorizationFactory(
                    connection.sessions,
                    connection.retrofit.create(WebSocketRenewalApi::class.java),
                    connection.json,
                ),
                connection.client,
            )
        val model = fixture.viewModel
        val store = ViewModelStore()
        val device = UiDevice.getInstance(instrumentation)
        val activity = ActivityScenario.launch(ComponentActivity::class.java)

        try {
            events.start()
            instrumentation.runOnMainSync { store.put("voice-renewal", model) }
            // The real Android frame clock avoids reentrant test-clock layout during IO updates.
            activity.onActivity { it.setContent { MaterialTheme { VoiceScreen(viewModel = model) } } }
            awaitCondition(20_000) { !model.state.value.loading }
            // Catalog selection has a separate UI journey; this cohort measures renewal.
            instrumentation.runOnMainSync {
                model.onAction(
                    VoiceAction.SelectModel(
                        model.state.value.models
                            .single { it.isLive }
                            .providerModel,
                    ),
                )
            }
            clickText(device, "  Start voice call")
            awaitCondition(30_000) { model.sessionState.value.connection == VoiceConnectionState.ACTIVE }

            val sustainedStarted = SystemClock.elapsedRealtime()
            val sessionId = checkNotNull(model.sessionState.value.sessionId)
            val saved = runBlocking { fixture.voices.session(sessionId) }

            assertEquals(1, connection.socketStarts["/live"]?.get())
            runBlocking { withTimeout(5_000) { events.connected.first { it } } }
            assertEquals(1, connection.socketStarts["/session"]?.get())

            val capture = fixture.audio.inputStarted
            val rtc =
                model.state.value.models
                    .single { it.isLive }
                    .appTransports
                    ?.preferred == "webrtc"
            if (rtc) {
                assertEquals(
                    false,
                    model.state.value.models
                        .single { it.isLive }
                        .appTransports
                        ?.websocketFallbackEnabled,
                )
                clickText(device, "Mute mic")
                awaitCondition(5_000) { model.sessionState.value.muted }
                runBlocking { fixture.runtime.sendText("Please say: the blue robot has seven green books.") }
            }

            var rtcBefore: JSONObject? = null

            if (rtc) {
                awaitCondition(20_000) {
                    rtcBefore = rtcReport(fixture, sessionId)
                    rtcBefore?.optDouble("playbackSeconds", 0.0)?.let { it > 0.0 } == true
                }
            }
            checkNotNull(device.wait(Until.findObject(By.desc("Record full call")), 10_000)).click()
            awaitCondition(10_000) { model.sessionState.value.recordingActive }

            var authority = connection.sessions.state.value as AuthSessionState.SignedIn
            repeat(2) {
                val previous = authority
                awaitCondition(330_000) {
                    assertContinuous(fixture, sessionId, capture, rtc)

                    val next = connection.sessions.state.value as? AuthSessionState.SignedIn
                    next != null &&
                        next.generation > previous.generation &&
                        Instant.now().epochSecond > previous.accessTokenExpiresAtEpochSeconds
                }
                authority = connection.sessions.state.value as AuthSessionState.SignedIn

                assertEquals(previous.authorizationSessionId, authority.authorizationSessionId)
                assertTrue(authority.accessTokenExpiresAtEpochSeconds > previous.accessTokenExpiresAtEpochSeconds)
            }
            awaitCondition(240_000) {
                assertContinuous(fixture, sessionId, capture, rtc)
                SystemClock.elapsedRealtime() - sustainedStarted >= 720_000
            }

            val sustainedMillis = SystemClock.elapsedRealtime() - sustainedStarted
            val after = runBlocking { fixture.voices.session(sessionId) }

            assertEquals(saved.epoch, after.epoch)
            assertEquals(saved.generation, after.generation)
            assertEquals(1, connection.socketStarts["/live"]?.get())
            assertEquals(1, connection.socketStarts["/session"]?.get())

            val rtcAfter = if (rtc) checkNotNull(rtcReport(fixture, sessionId)) else null

            if (rtcAfter != null) {
                val before = checkNotNull(rtcBefore)

                for (key in listOf("mediaGeneration", "room", "assistantTrackId", "microphoneTrackId", "epoch")) {
                    assertEquals("RTC identity changed: $key", before.get(key), rtcAfter.get(key))
                }

                assertEquals("rtc_track_statistics", rtcAfter.getString("provenance"))
                assertTrue(rtcAfter.getBoolean("playing"))
                assertTrue(rtcAfter.getDouble("playbackSeconds") > before.getDouble("playbackSeconds"))
                assertTrue(rtcAfter.getLong("receivedBytes") > before.getLong("receivedBytes"))
                assertTrue(System.currentTimeMillis() - rtcAfter.getLong("reportedAt") < 30_000)
                assertEquals(0L, fixture.audio.inputStarted)
            } else {
                assertTrue(fixture.audio.lastPosition.playedSamples > 24_000)
            }
            clickText(device, "End call")
            awaitCondition(10_000) { model.sessionState.value.connection == VoiceConnectionState.IDLE }
            runBlocking {
                connection.sessions.logout()
                withTimeout(5_000) { events.connected.first { !it } }
                fixture.report(
                    checkNotNull(bridge),
                    JSONObject()
                        .put("status", "passed")
                        .put("credentialRenewalCycles", 2)
                        .put("sustainedMillis", sustainedMillis)
                        .put("sameProviderEpoch", true)
                        .put("sameCapture", true)
                        .put("liveSocketConnections", 1)
                        .put("userSocketConnections", 1)
                        .put("recordingContinuous", true)
                        .put("appTransport", if (rtc) "webrtc" else "websocket")
                        .put("nativePlayedSamples", if (rtc) JSONObject.NULL else fixture.audio.lastPosition.playedSamples)
                        .put("rtcPlaybackSeconds", rtcAfter?.getDouble("playbackSeconds") ?: JSONObject.NULL)
                        .put("rtcReceivedBytes", rtcAfter?.getLong("receivedBytes") ?: JSONObject.NULL)
                        .put("sameMediaTracks", rtc)
                        .put("physicalAudibilityEstablished", false)
                        .put("logoutDisconnected", true),
                )
            }
        } finally {
            activity.close()
            instrumentation.runOnMainSync { store.clear() }
            runBlocking { fixture.close() }
        }
    }

    /** Three genuine calls share one production runtime and ViewModel; no process restart between calls. */
    @Test fun repeatedCallsDisposeMediaOnSameOwner() {
        val bridge = InstrumentationRegistry.getArguments().getString("nativeVoiceBridge")
        assumeTrue("Explicit disposable backend is required", bridge != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        grantAcceptanceMicrophone()
        val fixture = runBlocking { NativeVoiceLiveFixture.create(instrumentation.targetContext, checkNotNull(bridge)) }
        val model = fixture.viewModel
        val store = ViewModelStore()
        val device = UiDevice.getInstance(instrumentation)
        val activity = ActivityScenario.launch(ComponentActivity::class.java)
        val sessions = mutableSetOf<String>()
        val tracks = mutableSetOf<String>()

        try {
            instrumentation.runOnMainSync { store.put("voice-repeated", model) }
            activity.onActivity { it.setContent { MaterialTheme { VoiceScreen(viewModel = model) } } }
            awaitCondition(20_000) { !model.state.value.loading }
            val live =
                model.state.value.models
                    .single { it.isLive }
            instrumentation.runOnMainSync { model.onAction(VoiceAction.SelectModel(live.providerModel)) }
            val rtc = live.appTransports?.preferred == "webrtc"

            if (rtc) assertEquals(false, live.appTransports?.websocketFallbackEnabled)
            repeat(3) { index ->
                fixture.audio.beginLogicalCall()

                val outputBefore = fixture.audio.outputBytes.get()
                clickText(device, "  Start voice call")
                awaitCondition(30_000) { model.sessionState.value.connection == VoiceConnectionState.ACTIVE }
                val id = checkNotNull(model.sessionState.value.sessionId)

                assertTrue("Every call must have a fresh identity", sessions.add(id))
                assertEquals(index + 1, fixture.connection.socketStarts["/live"]?.get())
                assertEquals(false, model.sessionState.value.recordingActive)
                clickText(device, "Mute mic")
                awaitCondition(5_000) { model.sessionState.value.muted }
                runBlocking { fixture.runtime.sendText("Please say: this call has a fresh connection.") }

                if (rtc) {
                    awaitCondition(20_000) { rtcReport(fixture, id)?.optDouble("playbackSeconds", 0.0)?.let { it > 0.0 } == true }
                    assertTrue(
                        "A fresh call must not reuse its old receiver",
                        tracks.add(checkNotNull(rtcReport(fixture, id)).getString("assistantTrackId")),
                    )
                } else {
                    awaitCondition(20_000) {
                        fixture.audio.outputBytes.get() > outputBefore + 48_000 &&
                            fixture.audio.lastPosition.playedSamples > 24_000
                    }

                    assertTrue(fixture.audio.maxQueuedSamples.get() <= 24_000)
                }

                if (index == 0) {
                    checkNotNull(device.wait(Until.findObject(By.desc("Record full call")), 10_000)).click()
                    awaitCondition(10_000) { model.sessionState.value.recordingActive }
                }
                clickText(device, "End call")
                awaitCondition(10_000) { model.sessionState.value.connection == VoiceConnectionState.IDLE }
                awaitCondition(20_000) { runBlocking { fixture.voices.session(id) }.status == "closed" }

                assertEquals(0L, fixture.audio.lastPosition.queuedSamples)

                val completedOutput = fixture.audio.outputBytes.get()
                SystemClock.sleep(1_000)

                assertEquals("Ended calls cannot deliver more PCM", completedOutput, fixture.audio.outputBytes.get())
            }
            runBlocking {
                fixture.report(
                    checkNotNull(bridge),
                    JSONObject()
                        .put("status", "passed")
                        .put("repeatedCalls", 3)
                        .put("sameRuntimeOwner", true)
                        .put("freshSessionIdentities", sessions.size)
                        .put("recordingConsentReset", true)
                        .put("liveSocketConnections", fixture.connection.socketStarts["/live"]?.get())
                        .put("appTransport", if (rtc) "webrtc" else "websocket")
                        .put("freshReceiverIdentities", tracks.size)
                        .put("physicalAudibilityEstablished", false),
                )
            }
        } finally {
            activity.close()
            instrumentation.runOnMainSync { store.clear() }
            runBlocking { fixture.close() }
        }
    }

    private fun clickText(
        device: UiDevice,
        text: String,
    ) {
        val described = device.findObject(By.desc(text))

        if (described != null) {
            described.click()
            return
        }

        if (!device.hasObject(By.text(text))) {
            UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().text(text))
        }
        checkNotNull(device.wait(Until.findObject(By.text(text)), 10_000)).click()
    }

    private fun awaitCondition(
        timeoutMillis: Long,
        condition: () -> Boolean,
    ) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis

        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) { "Native condition timed out after $timeoutMillis ms" }
            SystemClock.sleep(100)
        }
    }

    // Observe the normal server-accepted RTC report without adding a test hook to production audio.
    private fun rtcReport(
        fixture: NativeVoiceLiveFixture,
        sessionId: String,
    ): JSONObject? {
        val request =
            Request
                .Builder()
                .url(fixture.connection.configuration.apiBaseUrl + "voice/sessions/" + sessionId)
                .build()
        return fixture.connection.client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "RTC session observation failed" }
            JSONObject(response.body.string()).getJSONObject("session").optJSONObject("rtcPlayback")
        }
    }

    private fun assertContinuous(
        fixture: NativeVoiceLiveFixture,
        sessionId: String,
        capture: Long,
        rtc: Boolean,
    ) {
        val state = fixture.viewModel.sessionState.value

        assertEquals(
            "recovery=${state.recoveryDiagnostic}; audio=${fixture.audio.playbackDiagnostic()}; stages=${fixture.diagnostics}",
            VoiceConnectionState.ACTIVE,
            state.connection,
        )
        assertEquals(sessionId, state.sessionId)
        assertTrue(state.recordingActive)
        assertEquals(rtc, state.muted)
        assertEquals(capture, fixture.audio.inputStarted)
    }
}
