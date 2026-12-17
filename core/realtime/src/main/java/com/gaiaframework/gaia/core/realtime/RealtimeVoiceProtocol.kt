package com.gaiaframework.gaia.core.realtime

import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal enum class RealtimeVoiceProtocol {
    Configured,
    Audio,
    CallTranscriptDelta,
    SourceTranscriptDelta,
    SourceTranscriptDone,
    TranslationDelta,
    TranslationDone,
    PlaybackContinuation,
    Error,
    Ignored,
}

internal fun realtimeVoiceEventKind(type: String?): RealtimeVoiceProtocol = REALTIME_EVENT_TYPES[type] ?: RealtimeVoiceProtocol.Ignored

internal fun VoiceSessionConfiguration.configureEnvelope(): String =
    if (mode == VoiceSessionMode.Translation) translationEnvelope() else voiceEnvelope()

private fun VoiceSessionConfiguration.voiceEnvelope(): String =
    buildJsonObject {
        put("type", "realtime.configure")
        putJsonObject("payload") {
            put("useAudio", true)
            instructions.nonBlank()?.let { put("instructions", it) }
            model.nonBlank()?.let { put("model", it) }
            voice.nonBlank()?.let { put("voice", it) }
            toolNames?.let { selected ->
                putJsonArray("tools") {
                    // A routine proposal needs the managed Run review path. Don't let an
                    // empty explicit selection turn into the server's default tool set.
                    selected.distinct().filterNot { it == "propose_routine" }.forEach { name ->
                        addJsonObject { put("name", name) }
                    }
                }
            }
        }
    }.toString()

private fun VoiceSessionConfiguration.translationEnvelope(): String =
    buildJsonObject {
        put("type", "realtime.translation.configure")
        putJsonObject("payload") {
            put("targetLanguage", targetLanguage)
            put("noiseReductionEnabled", noiseReductionEnabled)
        }
    }.toString()

private fun String?.nonBlank(): String? = this?.trim()?.takeIf(String::isNotEmpty)

private val REALTIME_EVENT_TYPES =
    mapOf(
        "realtime.configured" to RealtimeVoiceProtocol.Configured,
        "realtime.translation.configured" to RealtimeVoiceProtocol.Configured,
        "response.output_audio.delta" to RealtimeVoiceProtocol.Audio,
        "realtime.translation.output_audio.delta" to RealtimeVoiceProtocol.Audio,
        "session.output_audio.delta" to RealtimeVoiceProtocol.Audio,
        "response.output_audio_transcript.delta" to RealtimeVoiceProtocol.CallTranscriptDelta,
        "realtime.translation.input_transcript.delta" to RealtimeVoiceProtocol.SourceTranscriptDelta,
        "session.input_transcript.delta" to RealtimeVoiceProtocol.SourceTranscriptDelta,
        "realtime.translation.input_transcript.done" to RealtimeVoiceProtocol.SourceTranscriptDone,
        "session.input_transcript.done" to RealtimeVoiceProtocol.SourceTranscriptDone,
        "realtime.translation.output_transcript.delta" to RealtimeVoiceProtocol.TranslationDelta,
        "session.output_transcript.delta" to RealtimeVoiceProtocol.TranslationDelta,
        "realtime.translation.output_transcript.done" to RealtimeVoiceProtocol.TranslationDone,
        "session.output_transcript.done" to RealtimeVoiceProtocol.TranslationDone,
        "realtime.response.continuation.waiting_for_playback" to RealtimeVoiceProtocol.PlaybackContinuation,
        "error" to RealtimeVoiceProtocol.Error,
    )
