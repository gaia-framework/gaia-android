package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class VoiceImageUploadDto(
    val dataUrl: String,
)

@Serializable
data class VoiceImageUploadedDto(
    val mediaId: String,
)

@Serializable
data class VoiceModelDto(
    val id: String,
    val displayName: String,
    val provider: String,
    val providerModel: String,
    val runtime: String,
    val protocolVersion: Int,
    val websocketRoute: String,
    val voices: List<RealtimeVoiceDto> = emptyList(),
    val defaultVoice: String = "",
    val isDefault: Boolean = false,
    val availability: VoiceAvailabilityDto = VoiceAvailabilityDto(),
    val capabilities: VoiceCapabilitiesDto = VoiceCapabilitiesDto(),
    val appTransports: VoiceAppTransportsDto? = null,
    val defaultDelegationMode: String? = null,
)

@Serializable
data class VoiceAppTransportsDto(
    val supported: List<String> = listOf("websocket"),
    val preferred: String = "websocket",
    val websocketFallbackEnabled: Boolean = false,
)

@Serializable
data class VoiceAvailabilityDto(
    val configured: Boolean = false,
    val access: String = "unverified",
)

@Serializable
data class VoiceCapabilitiesDto(
    val continuousAudio: Boolean = false,
    val continuousVideo: Boolean = false,
    val videoStreamFps: Int? = null,
    val textContext: Boolean = true,
    val delegatedWork: Boolean? = null,
    val delegationModes: List<String>? = null,
    val fullCallRecording: Boolean = false,
    val alignedAssistantRecording: Boolean = false,
)

@Serializable
data class VoiceCatalogDto(
    val models: List<VoiceModelDto> = emptyList(),
)

@Serializable
data class VoiceCaptionDto(
    val id: String,
    val messageId: String,
    val speaker: String,
    val text: String,
    val revision: Long,
    val index: Int,
    val epoch: Int,
    val partial: Boolean = false,
)

@Serializable
data class VoiceRecordingDto(
    val id: String,
    val sessionId: String,
    val epoch: Int,
    val index: Int,
    val kind: String,
    val status: String,
    val startMs: Double,
    val endMs: Double,
    val mediaId: String? = null,
    val media: VoiceRecordingMediaDto? = null,
    val timing: String,
    val outputProvenance: String,
)

@Serializable
data class VoiceRecordingMediaDto(
    val mediaId: String,
    val url: String,
)

@Serializable
data class VoiceRecordingsDto(
    val recordings: List<VoiceRecordingDto> = emptyList(),
)

@Serializable
data class VoiceSessionDto(
    val sessionId: String,
    val conversationId: String,
    val status: String,
    val epoch: Int,
    val generation: Int,
    val usageSeconds: Double? = null,
    val startedAt: Long? = null,
    val updatedAt: Long? = null,
    val recordingStatus: String? = null,
)

@Serializable
data class VoiceTaskAssociationDto(
    val taskId: String,
    val runId: String? = null,
    val status: String,
)

@Serializable
data class VoiceSessionSnapshotDto(
    val session: VoiceSessionDto,
    val entries: List<VoiceCaptionDto> = emptyList(),
    val tasks: List<VoiceTaskAssociationDto> = emptyList(),
)
