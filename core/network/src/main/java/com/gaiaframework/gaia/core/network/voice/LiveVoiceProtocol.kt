package com.gaiaframework.gaia.core.network.voice

import com.gaiaframework.gaia.core.model.VoiceVideoFrame
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URI
import java.util.Base64
import java.util.UUID

data class LiveVoiceEvent(
    val type: String,
    val sessionId: String?,
    val payload: JsonObject,
    val commandId: String? = null,
)

/** A session may disable camera input even when the selected catalog entry allows it. */
fun JsonObject.allowsLiveVideo(): Boolean {
    val model = this["model"] as? JsonObject ?: return false
    val capabilities = model["capabilities"] as? JsonObject ?: return false
    if (capabilities["continuousVideo"] != JsonPrimitive(true)) return false
    return model["id"] != JsonPrimitive("openai:gpt-live-1.2") || liveVideoStreamFps() != null
}

fun JsonObject.liveVideoStreamFps(): Int? {
    val capabilities = (this["model"] as? JsonObject)?.get("capabilities") as? JsonObject ?: return null
    if (capabilities["continuousVideo"] != JsonPrimitive(true)) return null
    val rate = capabilities["videoStreamFps"] as? JsonPrimitive
    return rate
        ?.takeUnless { it.isString }
        ?.intOrNull
        ?.takeIf { it > 0 }
        ?.coerceAtMost(60)
}

private fun ByteArray.hasAnnexBPrefix(): Boolean =
    this[0].toInt() == 0 &&
        this[1].toInt() == 0 &&
        (this[2].toInt() == 1 || (this[2].toInt() == 0 && this[3].toInt() == 1))

data class LiveVoiceConfigureOptions(
    val toolNames: List<String>? = null,
    val voiceInstructions: String? = null,
    val transports: List<String> = listOf("websocket"),
    val supportsSubagents: Boolean = false,
    val supportsAgentTeams: Boolean = false,
    val delegationMode: String? = null,
)

/** One connection's ordered GAIA v1 envelope codec; it never parses translation/provider events. */
class LiveVoiceProtocol(
    private val json: Json,
) {
    var sessionId: String? = null
        private set
    var epoch: Int = 0
        private set
    var generation: Int = 0
        private set
    private var eventSequence = -1L
    private var audioSequence = 0L
    private var inputSamples = 0L
    private var readyNanos = 0L
    private var established = false
    private var videoEnabled = false
    private var streamEnabled = false
    private var rtcSupported = false
    var mediaGeneration: Int = 0
        private set
    private var selection: LiveSelection? = null

    @Synchronized
    fun configure(
        modelId: String,
        conversationId: String,
        voice: String?,
        recoverSessionId: String?,
        options: LiveVoiceConfigureOptions = LiveVoiceConfigureOptions(),
    ): String {
        check(selection == null) { "Voice is already configured." }
        require(options.transports.isNotEmpty() && options.transports.all { it in setOf("websocket", "webrtc") })
        rtcSupported = "webrtc" in options.transports
        selection = LiveSelection(modelId, conversationId, voice, recoverSessionId)

        return buildJsonObject {
            put("version", 1)
            put("id", UUID.randomUUID().toString())
            put("type", "voice.session.configure")
            putJsonObject("payload") {
                put("modelId", modelId)
                put("conversationId", conversationId)
                put("clientCapabilities", clientCapabilities(options))
                if (recoverSessionId == null && options.delegationMode != null) {
                    require(options.delegationMode == "client" || options.delegationMode == "responses")
                    put("delegationMode", options.delegationMode)
                }
                voice?.let { put("voice", it) }
                recoverSessionId?.let { put("recoverSessionId", it) }
                options.voiceInstructions?.let {
                    require(it.length <= 8_000) { "Voice guidance exceeds the call limit." }
                    put("voiceInstructions", it)
                }
                options.toolNames?.let { put("tools", toolSelection(it)) }
            }
        }.toString().boundedCommand()
    }

    private fun toolSelection(names: List<String>): JsonArray {
        require(names.size <= 128 && names.distinct().size == names.size && names.all { it.isNotEmpty() && it.length <= 128 })
        return JsonArray(names.map { name -> buildJsonObject { put("name", name) } })
    }

    private fun clientCapabilities(options: LiveVoiceConfigureOptions) =
        buildJsonObject {
            put("transports", JsonArray(options.transports.map(::JsonPrimitive)))
            if (options.supportsSubagents) put("subagents", true)
            if (options.supportsSubagents && options.supportsAgentTeams) put("agentTeams", true)
        }

    @Synchronized
    fun accept(text: String): LiveVoiceEvent? {
        require(text.toByteArray(Charsets.UTF_8).size <= LiveVoiceEnvelope.MAXIMUM_EVENT_BYTES) { "Voice event exceeds its limit." }

        return acceptRoot(json.parseToJsonElement(text).jsonObject)
    }

    @Synchronized
    fun accept(envelope: LiveVoiceEnvelope): LiveVoiceEvent? {
        require(envelope.byteCount <= LiveVoiceEnvelope.MAXIMUM_EVENT_BYTES) { "Voice event exceeds its limit." }

        return acceptRoot(envelope.decoded.getOrThrow())
    }

    private fun acceptRoot(root: JsonObject): LiveVoiceEvent? {
        require(root.number("version") == 1) { "Unsupported voice protocol." }

        val type = root.string("type") ?: error("Voice event has no type.")
        val payload = root["payload"] as? JsonObject ?: error("Voice event has no payload.")
        val sequence = (root["sequence"] as? JsonPrimitive)?.longOrNull

        if (sequence != null && sequence <= eventSequence) return null
        if (!admit(root, type)) return null
        if (!acceptSequence(root)) return null
        return LiveVoiceEvent(type, sessionId, payload, root.string("commandId"))
    }

    private fun admit(
        root: JsonObject,
        type: String,
    ): Boolean {
        if (sessionId != null && !matchesIdentity(root)) return false
        return when (type) {
            "voice.session.media" -> admitMedia(root)
            "voice.session.ready" -> admitReady(root)
            "voice.audio.delta" -> established && mediaGeneration == 0
            "voice.error" -> true
            else -> sessionId != null
        }
    }

    private fun admitReady(root: JsonObject): Boolean {
        if (established) return false
        ready(root)
        established = true
        return true
    }

    private fun admitMedia(root: JsonObject): Boolean {
        require(rtcSupported) { "RTC was not advertised." }

        val requested = selection ?: error("Voice has not been configured.")
        requested.validateIdentity(root)
        val grant = root["payload"]!!.jsonObject["grant"]!!.jsonObject
        val next = grant.number("mediaGeneration") ?: error("Missing media generation.")

        require(next > 0 && grant.string("transport") == "webrtc")

        if (next <= mediaGeneration) return false
        validateGrant(grant)
        setIdentity(root)
        mediaGeneration = next
        return true
    }

    private fun matchesIdentity(root: JsonObject): Boolean =
        root.string("sessionId") == sessionId && root.number("epoch") == epoch && root.number("generation") == generation

    private fun ready(root: JsonObject) {
        val requested = selection ?: error("Voice has not been configured.")
        requested.validate(root)
        setIdentity(root)
        videoEnabled = root.getValue("payload").jsonObject.allowsLiveVideo()
        streamEnabled = root.getValue("payload").jsonObject.liveVideoStreamFps() != null
        readyNanos = System.nanoTime()
    }

    private fun setIdentity(root: JsonObject) {
        val sequence = (root["sequence"] as? JsonPrimitive)?.longOrNull

        require(sequence != null && sequence >= 0) { "Voice admission has no receipt sequence." }
        require((root.number("epoch") ?: 0) > 0 && (root.number("generation") ?: 0) > 0)
        sessionId = root.string("sessionId")?.takeIf(String::isNotBlank) ?: error("Voice readiness has no session identity.")
        epoch = root.number("epoch") ?: error("Voice readiness has no provider epoch.")
        generation = root.number("generation") ?: error("Voice readiness has no connection generation.")
        require(epoch > 0 && generation > 0) { "Invalid voice session generation." }
        readyNanos = System.nanoTime()
    }

    private fun acceptSequence(root: JsonObject): Boolean {
        val sequence = (root["sequence"] as? JsonPrimitive)?.longOrNull

        if (sessionId != null) require(sequence != null && sequence >= 0) { "Voice event has no valid receipt sequence." }
        if (sequence != null) {
            if (sequence <= eventSequence) return false
            eventSequence = sequence
        }

        return true
    }

    @Synchronized
    fun command(
        type: String,
        payload: JsonObject = buildJsonObject {},
        id: String = UUID.randomUUID().toString(),
    ): String {
        check(sessionId != null) { "Voice is not ready." }

        require(type != "voice.input.video") { "Use the video frame encoder." }
        if (type == "voice.input.text") check(established) { "Voice input is not ready." }
        return envelope(type, payload, id).boundedCommand()
    }

    /** Only ephemeral camera frames have a larger envelope. They are never retried or acknowledged. */
    @Synchronized
    fun video(frame: VoiceVideoFrame): String {
        check(established && videoEnabled) { "Video input is unavailable for this call." }
        val bytes = frame.bytes
        require(bytes.size in 5..131_072)
        val payload =
            buildJsonObject {
                when (frame) {
                    is VoiceVideoFrame.Jpeg -> {
                        check(!streamEnabled) { "This call requires H.264 video." }
                        require(bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte())
                        require(bytes[bytes.lastIndex - 1] == 0xff.toByte() && bytes.last() == 0xd9.toByte())
                        put("jpeg", Base64.getEncoder().encodeToString(bytes))
                    }
                    is VoiceVideoFrame.H264 -> {
                        check(streamEnabled) { "Video streaming was not negotiated." }
                        require(frame.timestampMs >= 0 && frame.sequence >= 0)
                        require(bytes.hasAnnexBPrefix())
                        put("h264", Base64.getEncoder().encodeToString(bytes))
                        put("timestampMs", frame.timestampMs)
                        put("sequence", frame.sequence)
                    }
                }
            }
        return envelope("voice.input.video", payload, UUID.randomUUID().toString())
    }

    private fun envelope(
        type: String,
        payload: JsonObject,
        id: String,
    ): String =
        buildJsonObject {
            put("version", 1)
            put("id", id)
            put("type", type)
            put("sessionId", sessionId)
            put("epoch", epoch)
            put("generation", generation)
            put("payload", payload)
        }.toString()

    @Synchronized
    fun audio(pcm: ByteArray): ByteArray {
        check(established && mediaGeneration == 0) { "WebSocket audio is not ready." }

        val encoded = VoiceAudioFrame.encode(audioSequence++, inputSamples, (System.nanoTime() - readyNanos) / 1_000_000.0, pcm)
        inputSamples += pcm.size / 2

        return encoded
    }
}

private data class LiveSelection(
    val modelId: String,
    val conversationId: String,
    val voice: String?,
    val recoverSessionId: String?,
) {
    fun validateIdentity(root: JsonObject) {
        require(root.string("conversationId") == conversationId) { "Unexpected voice conversation." }
        require(recoverSessionId == null || root.string("sessionId") == recoverSessionId) { "Unexpected replacement session." }
    }

    fun validate(root: JsonObject) {
        validateIdentity(root)
        val payload = root["payload"] as? JsonObject ?: error("Voice readiness has no payload.")

        require(voice == null || payload.string("voice") == voice) { "Unexpected effective voice." }

        val model = payload["model"] as? JsonObject ?: error("Voice readiness has no model.")

        require(model.string("id") == modelId && model.string("runtime") == "live") { "Unexpected effective voice model." }
        require(
            model.number("protocolVersion") == 1 && model.string("websocketRoute") == "/live",
        ) { "Unsupported effective voice protocol." }
        validateAudio(model["audio"] as? JsonObject)
    }

    private fun validateAudio(audio: JsonObject?) {
        require(audio?.string("encoding") == "pcm16le" && audio.number("sampleRate") == 24_000 && audio.number("channels") == 1) {
            "Unsupported effective voice audio format."
        }
    }
}

private fun validateGrant(grant: JsonObject) {
    val url = URI(grant.string("url") ?: error("Missing media URL."))

    require(url.scheme in setOf("ws", "wss") && !url.host.isNullOrBlank())
    require(url.userInfo == null && url.fragment == null)
    require(
        listOf("token", "room", "identity", "assistantIdentity", "assistantTrack", "microphoneTrack")
            .all { !grant.string(it).isNullOrBlank() },
    )
}

private fun String.boundedCommand(): String {
    require(toByteArray(Charsets.UTF_8).size <= 16_384) { "Voice command exceeds its serialized limit." }

    return this
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.number(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
