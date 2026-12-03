package com.gaiaframework.gaia.core.network.voice

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Pure bounded wire decoding. Connection admission remains in the protocol owner. */
class LiveVoiceEnvelope private constructor(
    internal val decoded: Result<JsonObject>,
    internal val byteCount: Int,
) {
    val root: JsonObject? get() = decoded.getOrNull()

    companion object {
        internal const val MAXIMUM_EVENT_BYTES = 524_288

        fun decode(
            json: Json,
            text: String,
        ): LiveVoiceEnvelope {
            val byteCount = text.toByteArray(Charsets.UTF_8).size
            val decoded =
                runCatching {
                    require(byteCount <= MAXIMUM_EVENT_BYTES) { "Voice event exceeds its limit." }
                    json.parseToJsonElement(text).jsonObject
                }
            return LiveVoiceEnvelope(decoded, byteCount)
        }
    }
}
