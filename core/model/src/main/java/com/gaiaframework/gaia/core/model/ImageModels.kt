package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonObject

data class CatalogModel(
    val id: String,
    val name: String,
    val type: String,
    val supportsTools: Boolean? = null,
    val supportsConversationalImageEditing: Boolean? = null,
    val inputModalities: List<String> = emptyList(),
    val outputModalities: List<String> = emptyList(),
    val imageCapabilities: ImageModelCapabilities? = null,
    val supportedReasoningEfforts: List<String> = emptyList(),
    val supportsMask: Boolean = false,
    val inputLimits: ChatInputLimits? = null,
    val videoUnderstanding: VideoUnderstandingCapabilities? = null,
    val supportsFastMode: Boolean = false,
)

data class ChatInputLimits(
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

data class VideoUnderstandingCapabilities(
    val allowedExecutionModes: List<String>,
    val defaultExecutionMode: String,
    val reviewModes: List<String>,
    val hostedFileExpirySeconds: Long? = null,
    val maxHostedVideoBytes: Long? = null,
)

data class ImageModelCapabilities(
    val sizes: List<String>,
    val maxOutputImages: Int?,
    val qualities: List<String>,
    val backgrounds: List<String>,
    val outputFormats: List<String>,
    val outputCompression: Boolean,
    val customSize: ImageCustomSize?,
)

data class ImageCustomSize(
    val multiple: Int?,
    val maxEdge: Int?,
    val minPixels: Long?,
    val maxPixels: Long?,
    val maxAspectRatio: Double?,
)

data class ToolFunction(
    val name: String,
    val description: String,
    val group: String,
    val parameters: JsonObject? = null,
    val provider: String = "",
)

data class ImageCatalog(
    val chatModels: List<CatalogModel> = emptyList(),
    val generationModels: List<CatalogModel> = emptyList(),
    val editingModels: List<CatalogModel> = emptyList(),
    val tools: List<ToolFunction> = emptyList(),
    val editingEnabled: Boolean = false,
    val maximumReferences: Int = 4,
    val discoveryFailed: Boolean = false,
    val editingDefaultModel: String? = null,
    val maxEditPixels: Int = 16_822_272,
    val offersInteractiveAnswers: Boolean = false,
    val codeChatFunctions: Set<String> = emptySet(),
)

data class BrushPoint(
    val x: Float,
    val y: Float,
)

data class MaskStroke(
    val points: List<BrushPoint>,
    val radius: Float,
    val erase: Boolean,
)

// In-memory composer state. Coordinates and radius are normalized to the source image.
class PaintedImageDraft(
    val sourceMediaId: String,
    val editor: String,
    val png: ByteArray,
    val strokes: List<MaskStroke>,
)

data class SavedImageReference(
    val mediaId: String,
    val url: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val fileSize: Long? = null,
    val urlExpiresAt: String? = null,
    val editMaskMediaId: String? = null,
    val paintedDraft: PaintedImageDraft? = null,
    val generationModel: String? = null,
    val layerDocumentId: String? = null,
) {
    fun runContent(): RunContent = RunContent(type = "image", mediaId = mediaId)

    fun displayedContent(): RunContent =
        RunContent(
            type = "image",
            mediaId = mediaId,
            url = url,
            fileName = fileName,
            mimeType = mimeType,
            fileSize = fileSize,
            urlExpiresAt = urlExpiresAt,
            editMaskMediaId = editMaskMediaId,
        )
}
