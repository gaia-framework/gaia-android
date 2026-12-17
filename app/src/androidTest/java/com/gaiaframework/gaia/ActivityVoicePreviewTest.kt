package com.gaiaframework.gaia

import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.activity.NetworkActivityRepository
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.network.ActivityApi
import com.gaiaframework.gaia.core.realtime.RealtimeTracking
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** An opt-in loopback bridge attaches a disposable account. Only synthetic PCM may go upstream. */
class ActivityVoicePreviewTest {
    @Test
    fun syntheticVoicePreviewLeavesBriefingAndTrackingUnchanged() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("gaiaPreviewVoicePort")?.toIntOrNull()
        assumeTrue(args.getString("gaiaPlanningFixture") == "true" && port != null && port in 1..65535)
        val repository = NetworkActivityRepository(localServer().create(ActivityApi::class.java))
        val before = runBlocking { repository.briefing(InsightScope()) }
        val root = "http://127.0.0.1:$port"
        val client =
            OkHttpClient
                .Builder()
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .build()
        val scenario = client.newCall(Request.Builder().url("$root/scenario").build()).execute().use { JSONObject(it.body.string()) }
        check(scenario.getBoolean("disposable"))
        val expected = scenario.getString("tool")
        check(expected in setOf("get_briefing", "use_routine", "plan_next_steps", "find_work"))
        val pcm = client.newCall(Request.Builder().url("$root/synthetic").build()).execute().use { it.body.bytes() }
        check(pcm.size in 4800..960000)
        val target = if (expected == "find_work") scenario.getJSONObject("work") else null
        val listener = PreviewListener(expected, scenario.getString("conversationId"), target)
        val socket = client.newWebSocket(Request.Builder().url("$root/voice").build(), listener)
        try {
            assertTrue(listener.ready.await(25, TimeUnit.SECONDS))
            runBlocking {
                for (offset in pcm.indices step 4800) {
                    check(socket.send(pcm.toByteString(offset, minOf(pcm.size - offset, 4800))))
                    delay(100)
                }
            }
            assertTrue(listener.finished.await(60, TimeUnit.SECONDS))
            assertFalse(listener.unexpected.get())
            assertTrue(listener.audio.get() >= 12000)
            val after = runBlocking { repository.briefing(InsightScope()) }
            assertEquals(before.revision, after.revision)
            assertEquals(before.since, after.since)
            assertEquals(before.plan, after.plan)
            assertEquals(before.goals, after.goals)
            assertEquals(before.routines, after.routines)
        } finally {
            pcm.fill(0)
            socket.cancel()
            client.connectionPool.evictAll()
        }
    }
}

private class PreviewListener(
    private val expected: String,
    conversation: String,
    private val target: JSONObject?,
) : WebSocketListener() {
    val ready = CountDownLatch(1)
    val finished = CountDownLatch(1)
    val unexpected = AtomicBoolean(false)
    val audio = AtomicLong()
    private var completed = false
    private val tracking =
        RealtimeTracking(conversation, {
            unexpected.set(true)
            false
        }) { if (it != null) unexpected.set(true) }

    override fun onMessage(
        webSocket: WebSocket,
        text: String,
    ) {
        tracking.receive(Json.parseToJsonElement(text).jsonObject)
        val envelope = JSONObject(text)
        val frame = envelope.optJSONObject("data")?.takeIf { it.has("type") } ?: envelope
        if (frame.optString("type") == "realtime.configured") ready.countDown()
        if (completed) receiveAudio(frame)
        val item = frame.optJSONObject("contentItem") ?: return
        if (item.optString("type") != "tool_invocation") return
        if (item.optString("functionName") != expected || item.has("pendingApproval")) unexpected.set(true)
        if (item.optString("status") == "completed") {
            if (target != null && !matchesTarget(item, target)) unexpected.set(true)
            completed = true
        }
    }

    private fun matchesTarget(
        item: JSONObject,
        target: JSONObject,
    ): Boolean {
        val result = item.optJSONObject("displayResult")?.optJSONObject("value") ?: return false
        val work = result.optJSONObject("work") ?: return false
        return result.optString("resolution") == "matched" &&
            work.optString("id") == target.getString("id") &&
            work.optString("status") == target.getString("status") &&
            work.optLong("revision") == target.getLong("revision")
    }

    override fun onMessage(
        webSocket: WebSocket,
        bytes: ByteString,
    ) {
        if (completed) countAudio(bytes.toByteArray())
    }

    private fun receiveAudio(frame: JSONObject) {
        when (frame.optString("type")) {
            "response.output_audio.delta" -> countAudio(Base64.getDecoder().decode(frame.getString("delta")))
            "response.done" -> if (audio.get() >= 12000) finished.countDown()
        }
    }

    private fun countAudio(pcm: ByteArray) {
        if (pcm.any { it.toInt() != 0 }) audio.addAndGet(pcm.size.toLong())
        pcm.fill(0)
    }
}
