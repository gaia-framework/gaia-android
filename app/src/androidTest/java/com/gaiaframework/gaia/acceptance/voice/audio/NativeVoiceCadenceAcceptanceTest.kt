package com.gaiaframework.gaia

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.realtime.live.LiveVoiceAudio
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Opt-in provider-free wall-clock preflight for exactly the source used by native Live acceptance. */
@RunWith(AndroidJUnit4::class)
class NativeVoiceCadenceAcceptanceTest {
    @Test
    fun fullUtteranceUsesAbsoluteClockWithoutDroppingReorderingOrBursting() =
        runBlocking {
            val bridge = InstrumentationRegistry.getArguments().getString("nativeVoiceCadenceBridge")
            assumeTrue("Explicit disposable PCM bridge required", bridge != null)
            val base = checkNotNull(bridge)
            require(URI(base).host == "127.0.0.1" && URI(base).port > 0 && URI(base).port != 3001)
            val client = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
            // Deliberately no /session request or OAuth restore: this preflight cannot consume auth or start a provider.
            val pcm =
                client.newCall(Request.Builder().url("$base/pcm").build()).execute().use {
                    check(it.isSuccessful)
                    it.body.bytes().also { bytes -> require(bytes.size in 1..2_000_000 && bytes.size % 2 == 0) }
                }
            grantAcceptanceMicrophone()
            val sourceFrames = (pcm.size + FRAME_BYTES - 1) / FRAME_BYTES
            val requiredFrames = sourceFrames + 50
            val captured = ByteArrayOutputStream()
            val times = Collections.synchronizedList(mutableListOf<Long>())
            val frames = AtomicInteger()
            var finished = CompletableDeferred<Unit>()
            val scope =
                CoroutineScope(
                    SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error -> finished.completeExceptionally(error) },
                )
            val factory = NativeVoiceAcceptanceAudio(InstrumentationRegistry.getInstrumentation().targetContext, pcm)
            lateinit var audio: LiveVoiceAudio
            audio =
                factory.create(
                    scope,
                    { bytes ->
                        times.add(System.nanoTime())
                        synchronized(captured) { captured.write(bytes) }
                        audio.play(bytes.copyOf())
                        if (frames.incrementAndGet() >= requiredFrames) finished.complete(Unit)
                        true
                    },
                    { finished.completeExceptionally(IllegalStateException(it)) },
                    { _, _ -> },
                )
            try {
                audio.start()
                withTimeout(25_000) { finished.await() }
                audio.stop()
                val stoppedFrames = frames.get()
                delay(150)
                assertEquals(stoppedFrames, frames.get())
                val actual = synchronized(captured) { captured.toByteArray() }
                assertArrayEquals(pcm, actual.copyOfRange(0, pcm.size))
                assertTrue(actual.copyOfRange(pcm.size, actual.size).all { it == 0.toByte() })
                val sendTimes = synchronized(times) { times.toList() }
                val maximumAgeNs = sendTimes.mapIndexed { index, time -> time - factory.inputStarted - index * FRAME_NS }.max()
                assertTrue("Absolute capture age must remain below the unchanged guard", maximumAgeNs < 200_000_000)
                val minimumIntervalNs = sendTimes.zipWithNext().minOf { (first, next) -> next - first }
                assertTrue("Synthetic capture interval compressed to $minimumIntervalNs ns", minimumIntervalNs >= 37_000_000)
                val maximumFramesInWindow = sendTimes.maxOf { first -> sendTimes.count { it in first until first + FRAME_NS } }
                assertTrue(maximumFramesInWindow <= 2)
                assertTrue(factory.outputBytes.get() >= pcm.size)
                assertTrue(factory.lastPosition.playedSamples > 0)
                val playedSamples = factory.lastPosition.playedSamples
                // Recovery keeps consumed source ownership; only a fresh logical call may replay the utterance.
                synchronized(captured) { captured.reset() }
                frames.set(0)
                finished = CompletableDeferred()
                audio.start()
                withTimeout(2_000) { while (frames.get() < 5) delay(10) }
                audio.stop()
                assertTrue(synchronized(captured) { captured.toByteArray().all { it == 0.toByte() } })
                val digest = MessageDigest.getInstance("SHA-256").digest(pcm).joinToString("") { "%02x".format(it) }
                val result =
                    JSONObject()
                        .put("status", "passed")
                        .put("scenario", "native-cadence-preflight")
                        .put("sourceBytes", pcm.size)
                        .put("sourceSha256", digest)
                        .put("sourceFrames", sourceFrames)
                        .put("capturedFrames", stoppedFrames)
                        .put("tailPaddingBytes", sourceFrames * FRAME_BYTES - pcm.size)
                        .put("maximumCaptureAgeUs", maximumAgeNs / 1_000)
                        .put("minimumIntervalUs", minimumIntervalNs / 1_000)
                        .put("maximumFramesIn40ms", maximumFramesInWindow)
                        .put("sourceExactOnce", true)
                        .put("trailingSilence", true)
                        .put("recoveryDoesNotReplaySource", true)
                        .put("outputBytes", factory.outputBytes.get())
                        .put("nativePlayedSamples", playedSamples)
                        .put("providerConnections", 0)
                client
                    .newCall(
                        Request
                            .Builder()
                            .url("$base/result")
                            .post(result.toString().toRequestBody("application/json".toMediaType()))
                            .build(),
                    ).execute()
                    .use { check(it.isSuccessful) }
            } finally {
                audio.stop()
                scope.cancel()
                client.dispatcher.cancelAll()
                client.connectionPool.evictAll()
            }
        }

    private companion object {
        const val FRAME_BYTES = 1_920
        const val FRAME_NS = 40_000_000L
    }
}
