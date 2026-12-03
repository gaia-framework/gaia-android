package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.model.TranscriptSegment
import com.gaiaframework.gaia.feature.transcription.TranscriptPhase
import com.gaiaframework.gaia.feature.transcription.TranscriptionUiState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

internal class TranscriptExport(
    val fileName: String,
    val mimeType: String,
    val content: String,
) {
    override fun toString(): String = "TranscriptExport(<redacted>)"
}

internal fun transcriptExport(
    state: TranscriptionUiState,
    structured: Boolean,
): TranscriptExport {
    if (!structured) return TranscriptExport("gaia-transcript.txt", "text/plain", state.result.text)
    val content =
        buildJsonObject {
            put("text", JsonPrimitive(state.result.text))
            put("complete", JsonPrimitive(state.phase == TranscriptPhase.Completed && !state.provisional))
            put("model", JsonPrimitive(state.resultModelId ?: state.form.modelId))
            put("languages", JsonArray(state.result.languages.map(::JsonPrimitive)))
            put("segments", JsonArray(state.result.segments.map(TranscriptSegment::exportJson)))
            put("words", JsonArray(state.result.words.map(TranscriptSegment::exportJson)))
        }
    return TranscriptExport("gaia-transcript.json", "application/json", content.toString())
}

private fun TranscriptSegment.exportJson() =
    buildJsonObject {
        put("id", JsonPrimitive(id))
        put("text", JsonPrimitive(text))
        put("speaker", speaker?.let(::JsonPrimitive) ?: JsonNull)
        put("startSeconds", startSeconds?.let(::JsonPrimitive) ?: JsonNull)
        put("endSeconds", endSeconds?.let(::JsonPrimitive) ?: JsonNull)
    }
