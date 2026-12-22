package com.gaiaframework.gaia.feature.media

import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.GenerationModel
import com.gaiaframework.gaia.core.model.LayerDocumentRequest
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.SavedImageReference

internal const val LAYER_PROMPT_LIMIT = 1000

private val rasterFormats = setOf("image/png", "image/jpeg", "image/webp")

// Keep original-provider editors first. A provider with explicit extraction models
// replaces its legacy source-only entry (which may appear on every image model).
internal fun CreationState.layerModels(
    original: String?,
    mimeType: String?,
): List<GenerationModel> {
    val models = catalogs["image"].orEmpty()
    val extractors =
        models
            .filter { it.capabilities.layerization == "design" || it.capabilities.layerization == "text" }
            .sortedByDescending { it.capabilities.layerization == "design" }
    val source =
        models.firstOrNull {
            it.id == original && it.capabilities.supportsLayerEditor && it.capabilities.layerization == null
        }
    val acceptsSource = mimeType == null || mimeType.substringBefore(';').lowercase() in rasterFormats
    return buildList {
        if (source != null && extractors.none { it.id.substringBefore('/') == source.id.substringBefore('/') }) add(source)
        if (acceptsSource) addAll(extractors)
    }
}

internal val MediaItem.readyImage get() = type == "image" && status == "ready" && id.isNotBlank()

internal data class LayerDraft(
    val svg: String,
    val edits: String = "{}",
)

internal enum class LayerFailure { BUSY, UNAVAILABLE, EXTRACTION }

internal data class LayerEditorState(
    val source: MediaItem,
    val models: List<GenerationModel>,
    val documentId: String? = null,
    val model: GenerationModel? = models.firstOrNull(),
    val prompt: String = "",
    val editableText: Boolean = true,
    val preparing: Boolean = false,
    val failure: LayerFailure? = null,
    val canResume: Boolean = false,
    val draft: LayerDraft? = null,
) {
    val guided get() = model?.capabilities?.layerization == "design"
    val canConfigure get() = !preparing && draft == null && documentId == null

    fun matches(reference: SavedImageReference) = source.id == reference.mediaId && documentId == reference.layerDocumentId

    fun failureFor(error: Exception) =
        when {
            (error as? GaiaServiceException)?.statusCode == 429 -> LayerFailure.BUSY
            documentId != null -> LayerFailure.UNAVAILABLE
            else -> LayerFailure.EXTRACTION
        }

    fun request(): LayerDocumentRequest? {
        if (!source.readyImage) return null
        if (documentId != null) {
            return LayerDocumentRequest(source.id, layerDocumentId = documentId).takeIf { documentId.isNotBlank() }
        }
        if (model == null || model !in models) return null
        return when (model.capabilities.layerization) {
            "design" ->
                LayerDocumentRequest(source.id, model.id, prompt.trim().ifEmpty { null }, editableText)
                    .takeIf { prompt.length <= LAYER_PROMPT_LIMIT }
            "text" -> LayerDocumentRequest(source.id, model.id)
            else ->
                LayerDocumentRequest(source.id)
                    .takeIf { model.id == source.generationModel && model.capabilities.supportsLayerEditor }
        }
    }
}
