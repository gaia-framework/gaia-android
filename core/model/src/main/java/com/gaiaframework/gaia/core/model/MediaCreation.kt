package com.gaiaframework.gaia.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class GenerationModel(
    val id: String,
    val displayName: String = "",
    val provider: String = "",
    val capabilities: GenerationCapabilities = GenerationCapabilities(),
)

@Serializable
data class GenerationCapabilities(
    val sizes: List<String> = emptyList(),
    val qualities: List<String> = emptyList(),
    val backgrounds: List<String> = emptyList(),
    val outputFormats: List<String> = emptyList(),
    val customSize: JsonObject? = null,
    val sourceOperations: List<String> = emptyList(),
    val upscaleSizes: List<String>? = null,
    val supportsLayerEditor: Boolean = false,
    val layerization: String? = null,
    val referenceImages: Boolean = false,
    val imageToVideo: Boolean = false,
    val firstLastFrames: Boolean = false,
    val startFrameOnly: Boolean = false,
    val maxReferences: Int = 0,
    val referenceLimits: ReferenceLimits? = null,
    val videoEditing: Boolean = false,
    val videoExtension: Boolean = false,
    val extensionVideoOnly: Boolean = false,
    val editPreservesDuration: Boolean = false,
    val automaticDuration: Boolean = false,
    val maxDuration: Int? = null,
    val durationControl: Boolean = false,
    val durationSeconds: Map<String, DurationRange> = emptyMap(),
    val resolutions: List<String> = emptyList(),
    val aspectRatios: List<String> = emptyList(),
    val renderModes: List<String> = emptyList(),
    val outputAudio: Boolean = false,
    val formats: List<String> = emptyList(),
    val audioReference: Boolean = false,
    val editing: Boolean = false,
    val minReferenceSeconds: Int? = null,
    val maxReferenceSeconds: Int? = null,
    val maxReferenceBytes: Long? = null,
    val uploadPartBytes: Int? = null,
) {
    val singleFrame get() = startFrameOnly || (imageToVideo && !referenceImages && !firstLastFrames)
}

@Serializable
data class ReferenceLimits(
    val maxImages: Int,
    val maxVideos: Int,
    val maxAudio: Int,
    val standaloneLastFrame: Boolean = false,
    val maxClipSeconds: Int? = null,
    val clipLimitPerReference: Boolean = false,
)

@Serializable
data class DurationRange(
    val min: Int,
    val max: Int,
    val default: Int,
    val allowedValues: List<Int>? = null,
)

@Serializable
data class VideoReference(
    val mediaId: String,
    val role: String,
)

@Serializable
data class LayerDocumentRequest(
    val sourceMediaId: String,
    val model: String? = null,
    val prompt: String? = null,
    val editableText: Boolean? = null,
    val layerDocumentId: String? = null,
)

@Serializable
data class GenerationRequest(
    val model: String,
    val prompt: String,
    val operation: String? = null,
    val sourceMediaId: String? = null,
    val size: String? = null,
    val quality: String? = null,
    val background: String? = null,
    val outputFormat: String? = null,
    val duration: Int? = null,
    val audio: Boolean? = null,
    val renderMode: String? = null,
    val aspectRatio: String? = null,
    val resolution: String? = null,
    val references: List<VideoReference>? = null,
    val format: String? = null,
    val referenceMediaId: String? = null,
    val editMediaId: String? = null,
)

data class LibraryUpload(
    val uri: String,
    val name: String,
    val mimeType: String,
)
