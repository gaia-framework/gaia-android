package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class TranscriptionCapabilitiesDto(
    val providers: List<TranscriptionProviderDto>,
    val defaults: TranscriptionDefaultsDto,
    val limits: TranscriptionLimitsDto,
)

@Serializable
data class TranscriptionProviderDto(
    val id: String,
    val configured: Boolean,
    val models: List<TranscriptionModelDto>,
)

@Serializable
data class TranscriptionDefaultsDto(
    val file: String? = null,
    val live: String? = null,
)

@Serializable
data class TranscriptionLimitsDto(
    val sessionMs: Long,
    val idleMs: Long,
    val finalizationMs: Long,
    val maxFrameBytes: Int,
)

@Serializable
data class TranscriptionModelDto(
    val id: String,
    val displayName: String,
    val modes: List<String>,
    val settings: List<String>,
    val formats: List<String>,
    val maxUploadBytes: Long? = null,
    val languageHintMode: String? = null,
    val languageHintFormat: String? = null,
    val maxKeywords: Int? = null,
    val maxAudioSeconds: Double? = null,
    val maxAnnotatedAudioSeconds: Double? = null,
    val maxSessionMs: Long? = null,
    val diarizationRequiresTimestamps: Boolean = false,
    val annotationExcludesKeywords: Boolean = false,
    val annotationsRequireCompletedFile: Boolean = false,
    val timestampGranularity: String? = null,
    val supportedLanguages: List<TranscriptionLanguageDto> = emptyList(),
    val delays: List<String> = emptyList(),
    val liveBehavior: String? = null,
    val turnDetections: List<String> = emptyList(),
)

@Serializable
data class TranscriptionLanguageDto(
    val code: String,
    val name: String = code,
)

@Serializable
data class TranscriptionResultDto(
    val text: String = "",
    val segments: List<TranscriptSegmentDto> = emptyList(),
    val languages: List<TranscriptionLanguageDto> = emptyList(),
    val words: List<TranscriptSegmentDto> = emptyList(),
)

@Serializable
data class TranscriptSegmentDto(
    val id: String = "",
    val text: String,
    val speaker: String? = null,
    val startSeconds: Double? = null,
    val endSeconds: Double? = null,
)

@Serializable
data class FileTranscriptEventDto(
    val type: String,
    val delta: String? = null,
    val result: TranscriptionResultDto? = null,
)

@Serializable
data class LiveTranscriptEventDto(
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
    val languages: List<TranscriptionLanguageDto> = emptyList(),
    val limits: TranscriptionLimitsDto? = null,
)
