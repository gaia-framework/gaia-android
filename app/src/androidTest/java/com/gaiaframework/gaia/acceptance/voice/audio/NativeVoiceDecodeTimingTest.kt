package com.gaiaframework.gaia

import android.os.Bundle
import android.os.Debug
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.network.auth.WebSocketRenewalClient
import com.gaiaframework.gaia.core.network.voice.LiveVoiceEnvelope
import com.gaiaframework.gaia.core.network.voice.LiveVoiceProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Base64

/** Silent interleaved decode measurement. Representative codec work, not real gate wait or audibility. */
@RunWith(AndroidJUnit4::class)
class NativeVoiceDecodeTimingTest {
    @Test
    fun interleavedReceiverDecodeCost() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val json = Json { ignoreUnknownKeys = true }
        val paths = listOf(DecodePath(scope, json, false), DecodePath(scope, json, true))
        val pcm = Base64.getEncoder().encodeToString(ByteArray(1_732))
        val frames =
            List(2_200) { index ->
                """{"version":1,"type":"voice.audio.delta","sessionId":"fixture-session",
            "conversationId":"fixture-conversation","epoch":1,"generation":1,"sequence":${index + 2},
            "payload":{"audioSequence":$index,"audio":"$pcm"}}"""
            }

        val deadline = System.nanoTime() + 30_000_000_000L

        try {
            for ((index, text) in frames.withIndex()) {
                check(System.nanoTime() < deadline) { "Decode diagnostic exceeded its bounded deadline" }

                val order = if (index % 2 == 0) paths else paths.reversed()

                for (path in order) path.process(text, index >= 600)
            }
            InstrumentationRegistry.getInstrumentation().sendStatus(
                0,
                Bundle().apply {
                    putString("stream", paths.joinToString("\n", postfix = "\n") { it.summary() })
                },
            )
        } finally {
            paths.forEach { it.close() }
            scope.cancel()
        }
    }

    private class DecodePath(
        scope: CoroutineScope,
        json: Json,
        private val singleEnvelope: Boolean,
    ) {
        private val authorization = WebSocketRenewalClient(scope, json, { error("No auth exchange expected") }, { true }, {})
        private val protocol = LiveVoiceProtocol(json)
        private val decoder = json
        private val pureDecode = NativeVoiceCallTiming()
        private val gatedWork = NativeVoiceCallTiming()
        private val auth = NativeVoiceCallTiming()
        private val application = NativeVoiceCallTiming()
        private val base64 = NativeVoiceCallTiming()
        private val combined = NativeVoiceCallTiming()

        init {
            protocol.configure("fixture-live", "fixture-conversation", "marin", null)
            protocol.accept(
                """{"version":1,"type":"voice.session.ready","sessionId":"fixture-session",
                "conversationId":"fixture-conversation","epoch":1,"generation":1,"sequence":1,
                "payload":{"voice":"marin","model":{"id":"fixture-live","runtime":"live",
                "protocolVersion":1,"websocketRoute":"/live","audio":{"encoding":"pcm16le",
                "sampleRate":24000,"channels":1}}}}""",
            )
        }

        fun process(
            text: String,
            measured: Boolean,
        ) {
            val started = System.nanoTime()
            val cpu = Debug.threadCpuTimeNanos()
            val pureStarted = System.nanoTime()
            val pureCpu = Debug.threadCpuTimeNanos()
            val envelope = if (singleEnvelope) LiveVoiceEnvelope.decode(decoder, text) else null
            val pureWall = System.nanoTime() - pureStarted
            val pureElapsedCpu = Debug.threadCpuTimeNanos() - pureCpu
            val gateStarted = System.nanoTime()
            val gateCpu = Debug.threadCpuTimeNanos()
            val authStarted = System.nanoTime()
            val authCpu = Debug.threadCpuTimeNanos()

            assertFalse(if (envelope == null) authorization.consume(text) else authorization.consume(envelope.root))

            val authWall = System.nanoTime() - authStarted
            val authElapsedCpu = Debug.threadCpuTimeNanos() - authCpu
            val appStarted = System.nanoTime()
            val appCpu = Debug.threadCpuTimeNanos()
            val event = if (envelope == null) protocol.accept(text) else protocol.accept(envelope)
            val appWall = System.nanoTime() - appStarted
            val appElapsedCpu = Debug.threadCpuTimeNanos() - appCpu

            assertNotNull(event)

            val decodeStarted = System.nanoTime()
            val decodeCpu = Debug.threadCpuTimeNanos()
            val decoded = Base64.getDecoder().decode(event!!.payload["audio"]!!.jsonPrimitive.content)
            val decodeWall = System.nanoTime() - decodeStarted
            val decodeElapsedCpu = Debug.threadCpuTimeNanos() - decodeCpu

            assertTrue(decoded.size == 1_732)
            decoded.fill(0)

            if (measured) {
                gatedWork.record(System.nanoTime() - gateStarted, Debug.threadCpuTimeNanos() - gateCpu)
                if (singleEnvelope) pureDecode.record(pureWall, pureElapsedCpu)
                combined.record(System.nanoTime() - started, Debug.threadCpuTimeNanos() - cpu)
                auth.record(authWall, authElapsedCpu)
                application.record(appWall, appElapsedCpu)
                base64.record(decodeWall, decodeElapsedCpu)
            }
        }

        fun summary(): String =
            "DECODE_TIMING mode=$singleEnvelope;pureDecode=${pureDecode.summary()};gatedWork=${gatedWork.summary()};" +
                "auth=${auth.summary()};application=${application.summary()};base64=${base64.summary()};" +
                "combined=${combined.summary()};interleaved=true;warmupFrames=600;audioDeviceCalls=0;providerCalls=0"

        fun close() = authorization.dispose()
    }
}
