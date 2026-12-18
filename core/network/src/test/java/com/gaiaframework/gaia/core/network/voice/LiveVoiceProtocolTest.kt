package com.gaiaframework.gaia.core.network.voice

import com.gaiaframework.gaia.core.model.VoiceVideoFrame
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class LiveVoiceProtocolTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun subagentsRequireExplicitReviewCapabilityOnBothNewAndRecoveredCalls() {
        for (recover in listOf(null, "saved-session")) {
            for (capable in listOf(false, true)) {
                val wire =
                    LiveVoiceProtocol(json).configure(
                        "live",
                        "conversation",
                        "marin",
                        recover,
                        LiveVoiceConfigureOptions(supportsSubagents = capable),
                    )
                val capabilities =
                    json
                        .parseToJsonElement(wire)
                        .jsonObject["payload"]!!
                        .jsonObject["clientCapabilities"]!!
                        .jsonObject
                assertEquals(if (capable) "true" else null, capabilities["subagents"]?.jsonPrimitive?.content)
            }
        }
    }

    @Test
    fun callToolsDistinguishInheritanceFromAnExplicitSelection() {
        for (tools in listOf(null, emptyList(), listOf("memory"))) {
            val wire =
                LiveVoiceProtocol(
                    json,
                ).configure("live", "conversation", "marin", null, LiveVoiceConfigureOptions(tools, "Speak Spanish."))
            assertEquals(
                "Speak Spanish.",
                json
                    .parseToJsonElement(wire)
                    .jsonObject["payload"]!!
                    .jsonObject["voiceInstructions"]!!
                    .jsonPrimitive.content,
            )
            val selected = json.parseToJsonElement(wire).jsonObject["payload"]!!.jsonObject["tools"]

            when {
                tools == null -> assertNull(selected)
                tools.isEmpty() -> assertEquals("[]", selected.toString())
                else -> assertEquals("""[{"name":"memory"}]""", selected.toString())
            }
        }

        assertThrows(IllegalArgumentException::class.java) {
            LiveVoiceProtocol(json).configure("live", "conversation", "marin", null, LiveVoiceConfigureOptions(listOf("memory", "memory")))
        }
    }

    @Test
    fun nestedPayloadAndConnectionIdentityRemainIntact() {
        val protocol = configured()
        val ready = protocol.accept(event("voice.session.ready", 1))!!

        assertEquals(
            "openai:gpt-live-1",
            ready.payload["model"]!!
                .jsonObject["id"]!!
                .jsonPrimitive.content,
        )
        val caption =
            protocol.accept(
                event("conversation.entry.updated", 2, """{"entry":{"id":"entry-a","revision":2,"text":"Hello"}}"""),
            )!!
        assertEquals(
            "entry-a",
            caption.payload["entry"]!!
                .jsonObject["id"]!!
                .jsonPrimitive.content,
        )
        val command = json.parseToJsonElement(protocol.command("voice.session.close")).jsonObject

        assertEquals("session-a", command["sessionId"]!!.jsonPrimitive.content)
        assertEquals("2", command["epoch"]!!.jsonPrimitive.content)
        assertEquals("3", command["generation"]!!.jsonPrimitive.content)
    }

    @Test
    fun discardsEarlyAudioAndObsoleteOrDuplicateEvents() {
        val protocol = configured()

        assertNull(protocol.accept(event("voice.audio.delta", 0)))
        protocol.accept(event("voice.session.ready", 1))
        assertNull(protocol.accept(event("voice.audio.delta", 2).replace("\"epoch\":2", "\"epoch\":1")))
        assertNull(protocol.accept(event("voice.audio.delta", 2).replace("\"generation\":3", "\"generation\":2")))
        assertNull(protocol.accept(event("voice.audio.delta", 2).replace("session-a", "session-b")))
        protocol.accept(event("voice.audio.delta", 2))
        assertNull(protocol.accept(event("voice.audio.delta", 2)))
        assertNull(protocol.accept(event("voice.session.ready", 3)))
        assertEquals("future.extension", protocol.accept(event("future.extension", 4))!!.type)
    }

    @Test
    fun rejectsIncompatibleAndOversizedEventsAndAudioBeforeReadiness() {
        val protocol = configured()

        assertThrows(IllegalStateException::class.java) { protocol.audio(ByteArray(1920)) }
        assertThrows(IllegalArgumentException::class.java) {
            protocol.accept(event("voice.session.ready", 1).replace("\"version\":1", "\"version\":2"))
        }

        assertThrows(IllegalArgumentException::class.java) { protocol.accept("x".repeat(524289)) }
    }

    @Test
    fun effectiveReadinessRejectsForeignConversationVoiceRuntimeAndFormatsBeforeAudio() {
        val valid = event("voice.session.ready", 1)

        for (invalid in listOf(
            valid.replace("conversation-a", "foreign"),
            valid.replace("marin", "cedar"),
            valid.replace("pcm16le", "opus"),
            valid.replace("24000", "48000"),
            valid.replace("\"channels\":1", "\"channels\":2"),
            valid.replace("\"runtime\":\"live\"", "\"runtime\":\"realtime\""),
        )) {
            val protocol = configured()

            assertThrows(IllegalArgumentException::class.java) { protocol.accept(invalid) }
            assertNull(protocol.sessionId)
        }

        val replacement = LiveVoiceProtocol(json)
        replacement.configure("openai:gpt-live-1", "conversation-a", "marin", "session-b")

        assertThrows(IllegalArgumentException::class.java) { replacement.accept(valid) }
    }

    @Test
    fun serializedCommandLimitIncludesJsonEscaping() {
        val protocol = configured()
        protocol.accept(event("voice.session.ready", 1))

        assertThrows(IllegalArgumentException::class.java) {
            protocol.command("voice.input.text", buildJsonObject { put("text", "\u0001".repeat(3000)) })
        }
    }

    @Test
    fun mediaAdmissionDoesNotEnableInputAndStaleGrantsCannotChangeGeneration() {
        val protocol = LiveVoiceProtocol(json)
        protocol.configure(
            "openai:gpt-live-1",
            "conversation-a",
            "marin",
            null,
            LiveVoiceConfigureOptions(transports = listOf("webrtc", "websocket")),
        )
        val grant = """{"grant":{"transport":"webrtc","mediaGeneration":1,"url":"wss://rtc.example",
            "token":"fixture","room":"room","identity":"client","assistantIdentity":"worker",
            "assistantTrack":"assistant","microphoneTrack":"microphone"}}"""

        assertEquals("voice.session.media", protocol.accept(event("voice.session.media", 2, grant))!!.type)
        assertEquals("session-a", protocol.sessionId)
        assertThrows(IllegalStateException::class.java) { protocol.audio(ByteArray(1920)) }
        assertThrows(IllegalStateException::class.java) { protocol.command("voice.input.text") }
        protocol.command("voice.media.ready", buildJsonObject { put("mediaGeneration", 1) })
        assertNull(protocol.accept(event("voice.session.media", 1, grant.replace(":1,", ":2,"))))
        assertEquals(1, protocol.mediaGeneration)
        assertEquals("voice.session.ready", protocol.accept(event("voice.session.ready", 3))!!.type)
        assertThrows(IllegalStateException::class.java) { protocol.audio(ByteArray(1920)) }
        protocol.command("voice.input.text", buildJsonObject { put("text", "hello") })
        assertThrows(IllegalArgumentException::class.java) { configured().accept(event("voice.session.media", 1, grant)) }

        val foreign = LiveVoiceProtocol(json)
        foreign.configure(
            "openai:gpt-live-1",
            "elsewhere",
            "marin",
            null,
            LiveVoiceConfigureOptions(transports = listOf("webrtc")),
        )

        assertThrows(IllegalArgumentException::class.java) { foreign.accept(event("voice.session.media", 1, grant)) }
        assertNull(foreign.sessionId)
    }

    @Test
    fun decodedEnvelopeRetainsIdentityAndSequenceAdmission() {
        val protocol = configured()
        val first = LiveVoiceEnvelope.decode(json, event("voice.session.ready", 1))

        assertNull(protocol.sessionId)
        assertEquals("voice.session.ready", protocol.accept(first)!!.type)

        val foreign = event("conversation.entry.updated", 100, "{}").replace("session-a", "elsewhere")

        assertNull(protocol.accept(LiveVoiceEnvelope.decode(json, foreign)))
        assertEquals(
            "conversation.entry.updated",
            protocol.accept(LiveVoiceEnvelope.decode(json, event("conversation.entry.updated", 2, "{}")))!!.type,
        )
        assertNull(protocol.accept(LiveVoiceEnvelope.decode(json, event("conversation.entry.updated", 2, "{}"))))

        val oldEpoch = event("conversation.entry.updated", 200, "{}").replace("\"epoch\":2", "\"epoch\":1")

        assertNull(protocol.accept(LiveVoiceEnvelope.decode(json, oldEpoch)))
        assertEquals(
            "conversation.entry.updated",
            protocol.accept(LiveVoiceEnvelope.decode(json, event("conversation.entry.updated", 3, "{}")))!!.type,
        )
    }

    @Test
    fun decodedEnvelopeRetainsByteBoundAndMalformedEventFailures() {
        val protocol = configured()

        for (text in listOf(" ".repeat(524_289), "\"" + "\u00e9".repeat(262_144) + "\"")) {
            val envelope = LiveVoiceEnvelope.decode(json, text)

            assertNull(envelope.root)
            assertEquals("Voice event exceeds its limit.", envelope.decoded.exceptionOrNull()?.message)

            val error = assertThrows(IllegalArgumentException::class.java) { protocol.accept(envelope) }

            assertEquals("Voice event exceeds its limit.", error.message)
            assertNull(protocol.sessionId)
        }

        assertThrows(IllegalArgumentException::class.java) { protocol.accept(LiveVoiceEnvelope.decode(json, "[]")) }
        assertThrows(IllegalArgumentException::class.java) { protocol.accept(LiveVoiceEnvelope.decode(json, "{")) }
        assertEquals("voice.session.ready", protocol.accept(LiveVoiceEnvelope.decode(json, event("voice.session.ready", 1)))!!.type)
    }

    @Test
    fun audioOnlyAndMalformedReadyEventsCannotEnableCameraFrames() {
        val jpeg = VoiceVideoFrame.Jpeg(byteArrayOf(-1, -40, -1, -32, -1, -39))
        val legacy = configured()
        legacy.accept(event("voice.session.ready", 1))
        assertThrows(IllegalStateException::class.java) { legacy.video(jpeg) }

        for (flag in listOf("false", "null", "\"true\"", "true")) {
            val model = "openai:gpt-live-1.2"
            val protocol = LiveVoiceProtocol(json)
            protocol.configure(model, "conversation-a", "marin", null)
            protocol.accept(event("voice.session.ready", 1, cameraReady(model, flag)))
            assertThrows(IllegalStateException::class.java) { protocol.video(jpeg) }
        }
    }

    @Test
    fun streamedFramesRequireNegotiatedRateAndAnnexB() {
        val model = "openai:gpt-live-1.2"

        fun configuredFor(rate: String): LiveVoiceProtocol {
            val protocol = LiveVoiceProtocol(json)
            protocol.configure(model, "conversation-a", "marin", null)
            protocol.accept(event("voice.session.ready", 1, cameraReady(model, "true,\"videoStreamFps\":$rate")))
            return protocol
        }
        val avc = VoiceVideoFrame.H264(byteArrayOf(0, 0, 0, 1, 101), 1234L, 3, keyFrame = true)
        val jpeg = VoiceVideoFrame.Jpeg(byteArrayOf(-1, -40, -1, -32, -1, -39))
        for (rate in listOf("null", "-1", "0", "\"30\"", "1.2")) {
            assertThrows(IllegalStateException::class.java) { configuredFor(rate).video(avc) }
            assertThrows(IllegalStateException::class.java) { configuredFor(rate).video(jpeg) }
        }
        val protocol = configuredFor("30")
        assertThrows(IllegalStateException::class.java) { protocol.video(jpeg) }
        val payload =
            json
                .parseToJsonElement(protocol.video(avc))
                .jsonObject
                .getValue("payload")
                .jsonObject
        assertEquals("""{"h264":"AAAAAWU=","timestampMs":1234,"sequence":3}""", payload.toString())
        assertThrows(IllegalArgumentException::class.java) {
            protocol.video(VoiceVideoFrame.H264(ByteArray(10), 1L, 0, true))
        }
        assertThrows(IllegalArgumentException::class.java) {
            protocol.video(VoiceVideoFrame.H264(avc.bytes, -1L, 0, true))
        }
    }

    @Test
    fun geminiCameraFramesKeepCallIdentityAndUseAnIndependentLimit() {
        val model = "google:gemini-live-1"
        val protocol = LiveVoiceProtocol(json)
        protocol.configure(model, "conversation-a", "marin", null)
        val jpeg = ByteArray(131_072)
        jpeg[0] = 0xff.toByte()
        jpeg[1] = 0xd8.toByte()
        jpeg[2] = 0xff.toByte()
        jpeg[jpeg.lastIndex - 1] = 0xff.toByte()
        jpeg[jpeg.lastIndex] = 0xd9.toByte()
        assertThrows(IllegalStateException::class.java) { protocol.video(VoiceVideoFrame.Jpeg(jpeg)) }
        protocol.accept(event("voice.session.ready", 1, cameraReady(model, "true")))

        val wire = json.parseToJsonElement(protocol.video(VoiceVideoFrame.Jpeg(jpeg))).jsonObject
        assertEquals("voice.input.video", wire.getValue("type").jsonPrimitive.content)
        assertEquals("session-a", wire.getValue("sessionId").jsonPrimitive.content)
        assertEquals("2", wire.getValue("epoch").jsonPrimitive.content)
        assertEquals("3", wire.getValue("generation").jsonPrimitive.content)
        val data = wire.getValue("payload").jsonObject
        assertEquals(setOf("jpeg"), data.keys)
        assertEquals(
            java.util.Base64
                .getEncoder()
                .encodeToString(jpeg),
            data.getValue("jpeg").jsonPrimitive.content,
        )

        assertThrows(IllegalArgumentException::class.java) { protocol.video(VoiceVideoFrame.Jpeg(ByteArray(4))) }
        assertThrows(IllegalArgumentException::class.java) { protocol.video(VoiceVideoFrame.Jpeg(jpeg + 0)) }
        assertThrows(IllegalArgumentException::class.java) { protocol.command("voice.input.video") }
        assertThrows(IllegalArgumentException::class.java) { protocol.command("voice.input.text", data) }
    }

    @Test
    fun delegationAppliesOnlyToNewCalls() {
        for (recover in listOf(null, "saved-session")) {
            for (mode in listOf(null, "client", "responses")) {
                val wire =
                    LiveVoiceProtocol(json).configure(
                        "live",
                        "conversation",
                        "voice",
                        recover,
                        LiveVoiceConfigureOptions(toolNames = listOf("weather"), delegationMode = mode),
                    )
                val payload =
                    json
                        .parseToJsonElement(wire)
                        .jsonObject
                        .getValue("payload")
                        .jsonObject
                assertEquals(mode.takeIf { recover == null }, payload["delegationMode"]?.jsonPrimitive?.content)
                assertEquals("""[{"name":"weather"}]""", payload["tools"].toString())
            }
        }
    }

    private fun configured() = LiveVoiceProtocol(json).also { it.configure("openai:gpt-live-1", "conversation-a", "marin", null) }

    private fun cameraReady(
        model: String,
        video: String,
    ) = """
        {"voice":"marin","model":{"id":"$model","runtime":"live","protocolVersion":1,"websocketRoute":"/live",
         "capabilities":{"continuousVideo":$video},"audio":{"encoding":"pcm16le","sampleRate":24000,"channels":1}}}
        """.trimIndent()

    private fun event(
        type: String,
        sequence: Int,
        payload: String = READY,
    ) = """
        {"version":1,"type":"$type","sessionId":"session-a","conversationId":"conversation-a",
        "epoch":2,"generation":3,"sequence":$sequence,"payload":$payload}
        """.trimIndent()

    private companion object {
        val READY =
            """
            {"voice":"marin","model":{"id":"openai:gpt-live-1","runtime":"live","protocolVersion":1,
            "websocketRoute":"/live","audio":{"encoding":"pcm16le","sampleRate":24000,"channels":1}}}
            """.trimIndent()
    }
}
