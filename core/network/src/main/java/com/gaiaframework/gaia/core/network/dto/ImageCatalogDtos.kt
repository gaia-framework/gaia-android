package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class ModelCatalogDto(
    val models: List<CatalogModelDto> = emptyList(),
)

@Serializable
data class CatalogModelDto(
    val id: String,
    val name: String? = null,
    val displayName: String? = null,
    val type: String? = null,
    val provider: String? = null,
    val providerModel: String? = null,
    val supportsInstructions: Boolean? = null,
    val supportsTools: Boolean? = null,
    val supportsConversationalImageEditing: Boolean? = null,
    val inputModalities: List<String> = emptyList(),
    val outputModalities: List<String> = emptyList(),
    val capabilities: ImageModelCapabilitiesDto? = null,
    val supportedReasoningEfforts: List<String> = emptyList(),
    val supportsMask: Boolean = false,
    val inputLimits: ChatInputLimitsDto? = null,
    val videoUnderstanding: VideoUnderstandingCapabilitiesDto? = null,
    val supportsFastMode: Boolean = false,
)

@Serializable
data class ChatInputLimitsDto(
    val maxAttachments: Int? = null,
    val maxImages: Int? = null,
    val maxVideos: Int? = null,
    val maxAudioFiles: Int? = null,
    val maxInlineBytes: Long? = null,
    val maxAudioDurationSeconds: Int? = null,
    val maxDecodedAudioBytes: Long? = null,
    val maxVideoUploadBytes: Long? = null,
    val uploadPartBytes: Int? = null,
    val maxAudioUploadBytes: Long? = null,
    val maxAudioRecordingSeconds: Int? = null,
    val audioSegmentSeconds: Int? = null,
)

@Serializable
data class VideoUnderstandingCapabilitiesDto(
    val allowedExecutionModes: List<String> = emptyList(),
    val defaultExecutionMode: String? = null,
    val reviewModes: List<String> = emptyList(),
    val hostedFileExpirySeconds: Long? = null,
    val maxHostedVideoBytes: Long? = null,
)

@Serializable
data class ImageModelCapabilitiesDto(
    val sizes: List<String> = emptyList(),
    val maxOutputImages: Int? = null,
    val qualities: List<String> = emptyList(),
    val backgrounds: List<String> = emptyList(),
    val outputFormats: List<String> = emptyList(),
    val outputCompression: Boolean = false,
    val customSize: ImageCustomSizeDto? = null,
)

@Serializable
data class ImageCustomSizeDto(
    val multiple: Int? = null,
    val maxEdge: Int? = null,
    val minPixels: Long? = null,
    val maxPixels: Long? = null,
    val maxAspectRatio: Double? = null,
)

@Serializable
data class ToolCatalogDto(
    val tools: List<ToolGroupDto> = emptyList(),
)

@Serializable
data class ToolGroupDto(
    val id: String,
    val functions: List<ToolFunctionDto> = emptyList(),
    val provider: String = "",
)

@Serializable
data class ToolFunctionDto(
    val name: String,
    val description: String = "",
    val parameters: JsonObject? = null,
)

@Serializable
data class EditingCapabilitiesDto(
    val enabled: Boolean = false,
    val defaultModel: String? = null,
    val models: List<CatalogModelDto> = emptyList(),
    val limits: EditingLimitsDto? = null,
)

@Serializable
data class EditingLimitsDto(
    val maxInputImages: Int = 4,
    val maxInputPixels: Int = 16_822_272,
)
