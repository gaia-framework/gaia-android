package com.gaiaframework.gaia.core.realtime

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RealtimeVoiceProtocolTest {
    @Test
    fun `call configuration sends selected model and voice`() {
        val envelope =
            VoiceSessionConfiguration(
                provider = "openai",
                mode = VoiceSessionMode.Call,
                model = "gpt-realtime-2.1",
                voice = "alloy",
            ).configureEnvelope()

        val json = Json.parseToJsonElement(envelope).jsonObject
        val payload = json.getValue("payload").jsonObject
        assertEquals("gpt-realtime-2.1", payload.getValue("model").jsonPrimitive.content)
        assertEquals("alloy", payload.getValue("voice").jsonPrimitive.content)
    }

    @Test
    fun `translation configuration matches GAIA wire contract`() {
        val envelope =
            VoiceSessionConfiguration(
                provider = "openai",
                mode = VoiceSessionMode.Translation,
                model = "gpt-realtime",
                targetLanguage = "fr",
                noiseReductionEnabled = false,
            ).configureEnvelope()

        val json = Json.parseToJsonElement(envelope).jsonObject
        val payload = json.getValue("payload").jsonObject
        assertEquals("realtime.translation.configure", json.getValue("type").jsonPrimitive.content)
        assertEquals("fr", payload.getValue("targetLanguage").jsonPrimitive.content)
        assertEquals(false, payload.getValue("noiseReductionEnabled").jsonPrimitive.boolean)
        assertFalse(payload.containsKey("model"))
    }

    @Test
    fun `classifies all translation transcript aliases`() {
        assertEquals(
            RealtimeVoiceProtocol.SourceTranscriptDelta,
            realtimeVoiceEventKind("session.input_transcript.delta"),
        )
        assertEquals(
            RealtimeVoiceProtocol.TranslationDone,
            realtimeVoiceEventKind("realtime.translation.output_transcript.done"),
        )
        assertEquals(RealtimeVoiceProtocol.Ignored, realtimeVoiceEventKind("future.event"))
    }
}
