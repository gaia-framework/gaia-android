package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ChatInputLimits
import com.gaiaframework.gaia.core.model.CodeChatTools
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.ImageCustomSize
import com.gaiaframework.gaia.core.model.ImageModelCapabilities
import com.gaiaframework.gaia.core.model.PresentationTool
import com.gaiaframework.gaia.core.model.ToolFunction
import com.gaiaframework.gaia.core.model.VideoUnderstandingCapabilities
import com.gaiaframework.gaia.core.model.reservedChatTool
import com.gaiaframework.gaia.core.network.ImageCatalogApi
import com.gaiaframework.gaia.core.network.dto.CatalogModelDto
import com.gaiaframework.gaia.core.network.dto.ToolCatalogDto
import com.gaiaframework.gaia.core.network.dto.VideoUnderstandingCapabilitiesDto
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkImageCatalogRepository
    @Inject
    constructor(
        private val api: ImageCatalogApi,
    ) : ImageCatalogRepository {
        override suspend fun functions(): List<ToolFunction> = api.tools().functions()

        private fun ToolCatalogDto.functions(): List<ToolFunction> =
            tools.flatMap { group ->
                if (PresentationTool.reserved(group.id) || group.id == CodeChatTools.GROUP) {
                    emptyList()
                } else {
                    group.functions
                        .filterNot { reservedChatTool(it.name) }
                        .map { ToolFunction(it.name, it.description, group.id, it.parameters, group.provider) }
                }
            }

        private fun ToolCatalogDto.codeFunctions() =
            tools
                .filter { it.id == CodeChatTools.GROUP || it.id == "gaiaCodeDelegation" }
                .flatMap { it.functions }
                .map { it.name }
                .filter { it in CodeChatTools.all && it != CodeChatTools.GROUP }
                .toSet()

        override suspend fun discover(): ImageCatalog {
            val chats = safely { api.models("llm") }
            val images = safely { api.models("image") }
            val tools = safely { api.tools() }
            val editing = safely { api.editing() }
            return ImageCatalog(
                chatModels =
                    chats
                        ?.models
                        .orEmpty()
                        .filter { it.type == null || it.type == "llm" }
                        .map { it.model("llm") },
                generationModels = images?.models.orEmpty().map { it.model("image") },
                editingModels = editing?.models.orEmpty().map { it.model("image") },
                tools =
                    tools?.functions().orEmpty().distinctBy { it.name },
                codeChatFunctions = tools?.codeFunctions().orEmpty(),
                offersInteractiveAnswers =
                    tools?.tools?.any { group ->
                        group.provider == "gaia-framework" &&
                            group.id == PresentationTool.GROUP &&
                            group.functions.any { it.name == PresentationTool.FUNCTION }
                    } == true,
                editingEnabled = editing?.enabled == true,
                maximumReferences = (editing?.limits?.maxInputImages ?: 4).coerceIn(0, 4),
                discoveryFailed = chats == null || images == null || tools == null || editing == null,
                editingDefaultModel = editing?.defaultModel,
                maxEditPixels = (editing?.limits?.maxInputPixels ?: 16_822_272).coerceIn(1, 16_822_272),
            )
        }

        private fun CatalogModelDto.model(defaultType: String): CatalogModel =
            CatalogModel(
                id,
                displayName ?: name ?: id,
                type ?: defaultType,
                supportsTools,
                supportsConversationalImageEditing,
                inputModalities,
                outputModalities,
                capabilities?.let { caps ->
                    ImageModelCapabilities(
                        caps.sizes,
                        caps.maxOutputImages,
                        caps.qualities,
                        caps.backgrounds,
                        caps.outputFormats,
                        caps.outputCompression,
                        caps.customSize?.let { size ->
                            ImageCustomSize(size.multiple, size.maxEdge, size.minPixels, size.maxPixels, size.maxAspectRatio)
                        },
                    )
                },
                supportedReasoningEfforts = supportedReasoningEfforts,
                supportsMask = supportsMask,
                videoUnderstanding = videoUnderstanding?.toCapabilities(),
                supportsFastMode = supportsFastMode,
                inputLimits =
                    inputLimits?.let { limits ->
                        ChatInputLimits(
                            maxAttachments = limits.maxAttachments?.takeIf { it > 0 },
                            maxImages = limits.maxImages?.takeIf { it > 0 },
                            maxVideos = limits.maxVideos?.takeIf { it > 0 },
                            maxAudioFiles = limits.maxAudioFiles?.takeIf { it > 0 },
                            maxInlineBytes = limits.maxInlineBytes?.takeIf { it > 0 },
                            maxAudioDurationSeconds = limits.maxAudioDurationSeconds?.takeIf { it > 0 },
                            maxDecodedAudioBytes = limits.maxDecodedAudioBytes?.takeIf { it > 0 },
                            maxVideoUploadBytes = limits.maxVideoUploadBytes?.takeIf { it > 0 },
                            uploadPartBytes = limits.uploadPartBytes?.takeIf { it > 0 },
                            maxAudioUploadBytes = limits.maxAudioUploadBytes?.takeIf { it > 0 },
                            maxAudioRecordingSeconds = limits.maxAudioRecordingSeconds?.takeIf { it > 0 },
                            audioSegmentSeconds = limits.audioSegmentSeconds?.takeIf { it > 0 },
                        )
                    },
            )

        private suspend fun <T> safely(block: suspend () -> T): T? =
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
    }

private fun VideoUnderstandingCapabilitiesDto.toCapabilities(): VideoUnderstandingCapabilities? {
    val modes = allowedExecutionModes.filter { it in setOf("client", "server") }.distinct()
    val default = defaultExecutionMode?.takeIf { it in modes } ?: return null
    return VideoUnderstandingCapabilities(
        allowedExecutionModes = modes,
        defaultExecutionMode = default,
        reviewModes = reviewModes.filter { it in setOf("auto", "full", "range") }.distinct(),
        hostedFileExpirySeconds = hostedFileExpirySeconds?.takeIf { it > 0L },
        maxHostedVideoBytes = maxHostedVideoBytes?.takeIf { it > 0L },
    )
}
