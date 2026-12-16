package com.gaiaframework.gaia.acceptance.voice

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.realtime.RealtimeTracking
import com.gaiaframework.gaia.core.ui.voice.TrackingReviewDialog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

/** A disposable host sends synthetic speech and forwards the exact provider frames. No microphone or account credentials. */
class RealtimeTrackingJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun reviewReadOnlyRequest() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("gaiaTrackingVoicePort")?.toIntOrNull()
        assumeTrue(port != null && port in 1..65535)
        val base = "http://127.0.0.1:$port"
        val client = OkHttpClient.Builder().followRedirects(false).build()
        val fixture = client.newCall(Request.Builder().url("$base/scenario").build()).execute().use { JSONObject(it.body.string()) }
        check(fixture.getBoolean("disposable"))
        val conversation = fixture.getString("conversationId")
        val approve = fixture.getBoolean("approve")
        val state = MutableStateFlow(VoiceSessionState(VoiceConnectionState.ACTIVE, conversationId = conversation))
        lateinit var socket: WebSocket
        val tracking =
            RealtimeTracking(conversation, { socket.send(it) }) { review ->
                state.update { it.copy(trackingReview = review) }
            }
        compose.setContent {
            GaiaTheme(darkTheme = approve) {
                TrackingReviewDialog(state.collectAsState().value) { action ->
                    check(action is VoiceControlAction.TrackingDecision)
                    tracking.decide(action.requestId, action.approve)
                }
            }
        }
        val complete = AtomicBoolean()
        socket =
            client.newWebSocket(
                Request.Builder().url("$base/voice").build(),
                object : WebSocketListener() {
                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        if (text == "verified") complete.set(true) else tracking.receive(Json.parseToJsonElement(text).jsonObject)
                    }
                },
            )
        try {
            compose.waitUntil(75_000) { state.value.trackingReview != null }
            val pending = requireNotNull(state.value.trackingReview)
            assertEquals(fixture.getString("assignmentId"), pending.assignmentId)
            assertEquals(fixture.getInt("revision"), pending.revision)
            assertEquals("start", pending.command)
            compose.onNodeWithText("Start tracking?").assertExists()
            compose.onNodeWithText(pending.assignmentId).performScrollTo()
            val label = if (approve) "Approve" else "Reject"
            if (args.getString("gaiaActivityScreenshots") == "true") capture(label)
            compose.onNodeWithText(label).performClick()
            compose.waitUntil(65_000) { complete.get() && state.value.trackingReview == null }
        } finally {
            socket.cancel()
            client.connectionPool.evictAll()
        }
    }

    private fun capture(label: String) {
        val dialog = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        compose.activity.cacheDir.resolve("android-voice-$label.png").outputStream().use {
            assertTrue(dialog.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
