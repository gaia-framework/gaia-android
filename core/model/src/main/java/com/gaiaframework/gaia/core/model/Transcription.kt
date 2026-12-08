package com.gaiaframework.gaia.core.model

data class TranscriptionLimits(
    val sessionMs: Long,
    val idleMs: Long,
    val finalizationMs: Long,
    val maxFrameBytes: Int,
)

data class TranscriptionCapabilities(
    val models: List<TranscriptionModel>,
    val fileDefault: String?,
    val liveDefault: String?,
    val limits: TranscriptionLimits,
)

data class TranscriptionModel(
    val id: String,
    val displayName: String,
    val modes: List<String>,
    val settings: List<String>,
    val formats: List<String>,
    val maxUploadBytes: Long?,
    val languageHintMode: String? = null,
    val languageHintFormat: String? = null,
    val maxKeywords: Int? = null,
    val maxAudioSeconds: Double? = null,
    val maxAnnotatedAudioSeconds: Double? = null,
    val maxSessionMs: Long? = null,
    val diarizationRequiresTimestamps: Boolean = false,
    val annotationExcludesKeywords: Boolean = false,
    val timestampGranularity: String? = null,
    val languages: List<TranscriptionLanguage> = emptyList(),
    val delays: List<String> = emptyList(),
    val liveBehavior: String? = null,
    val turnDetections: List<String> = emptyList(),
    val annotationsRequireCompletedFile: Boolean = false,
)

data class TranscriptionLanguage(
    val code: String,
    val name: String = code,
)

data class TranscriptionOptions(
    val model: String,
    val prompt: String? = null,
    val keywords: List<String>? = null,
    val languages: List<String>? = null,
    val mode: String? = null,
    val diarization: Boolean? = null,
    val timestamps: Boolean? = null,
    val delay: String? = null,
    val turnDetection: String? = null,
)

data class TranscriptSegment(
    val id: String,
    val text: String,
    val speaker: String? = null,
    val startSeconds: Double? = null,
    val endSeconds: Double? = null,
) {
    override fun toString(): String = "TranscriptSegment(<redacted>)"
}

data class TranscriptionResult(
    val text: String = "",
    val segments: List<TranscriptSegment> = emptyList(),
    val languages: List<String> = emptyList(),
    val words: List<TranscriptSegment> = emptyList(),
) {
    override fun toString(): String = "TranscriptionResult(<redacted>)"
}

/** Operation-owned audio in memory. Never saved in navigation or form restoration state. */
class TranscriptionAudio(
    val name: String,
    val mimeType: String,
    private val content: ByteArray,
    val durationSeconds: Double? = null,
) {
    val byteCount: Int get() = content.size

    fun bytes(): ByteArray = content

    override fun toString(): String = "TranscriptionAudio(<redacted>)"
}

data class LiveTranscriptEvent(
    val type: String,
    val sessionId: String,
    val sequence: Long,
    val itemId: String? = null,
    val previousItemId: String? = null,
    val text: String? = null,
    val complete: Boolean? = null,
    val code: String? = null,
    val speaker: String? = null,
    val startSeconds: Double? = null,
    val endSeconds: Double? = null,
    val languages: List<String> = emptyList(),
    val limits: TranscriptionLimits? = null,
) {
    override fun toString(): String = "LiveTranscriptEvent(type=$type, sequence=$sequence)"
}
