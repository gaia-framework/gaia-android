package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.ImageCustomSize
import com.gaiaframework.gaia.core.model.ImageModelCapabilities
import com.gaiaframework.gaia.core.model.ToolFunction
import com.gaiaframework.gaia.core.network.ImageCatalogApi
import com.gaiaframework.gaia.core.network.dto.CatalogModelDto
import com.gaiaframework.gaia.core.network.dto.ToolCatalogDto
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
                group.functions.map { ToolFunction(it.name, it.description, group.id, it.parameters, group.provider) }
            }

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
