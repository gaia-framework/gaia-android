package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

object ImageResultProjection {
    fun images(item: RunContent): List<SavedImageReference> {
        if (item.status != "completed" || item.functionName !in imageFunctions) return emptyList()
        val outer = item.displayResult as? JsonObject ?: return emptyList()
        val result = (outer["value"] as? JsonObject) ?: outer
        val images = result["images"] as? JsonArray ?: return emptyList()
        return if (item.functionName == "layerize_image") {
            preparedImage(result, images)
        } else {
            images
                .mapNotNull { it as? JsonObject }
                .mapNotNull(::reference)
                .distinctBy { it.mediaId }
                .take(MAXIMUM_OUTPUTS)
        }
    }

    private fun preparedImage(
        result: JsonObject,
        images: JsonArray,
    ): List<SavedImageReference> {
        val source = (images.singleOrNull() as? JsonObject)?.let(::reference) ?: return emptyList()
        if (!mediaId.matches(source.mediaId)) return emptyList()
        val document = result.string("layerDocumentId")?.takeIf(mediaId::matches) ?: return emptyList()
        return listOf(source.copy(layerDocumentId = document))
    }

    fun reference(item: RunContent): SavedImageReference? =
        item.mediaId?.takeIf { it.isNotBlank() && item.type == "image" }?.let {
            SavedImageReference(it, item.url, item.fileName, item.mimeType, item.fileSize, item.urlExpiresAt, item.editMaskMediaId)
        }

    fun heading(item: RunContent): String? {
        val count = images(item).size
        if (count == 0) return null
        if (item.functionName == "layerize_image") return "Layered image"
        val label = if (item.functionName == "edit_image") "Edited image" else "Generated image"
        return label + if (count > 1) "s" else ""
    }

    private fun reference(value: JsonObject): SavedImageReference? {
        val id = value.string("mediaId")?.takeIf(String::isNotBlank) ?: return null
        val type = value.string("type")
        val mime = value.string("mimeType")
        if (type != null && type != "image") return null
        if (mime != null && !mime.startsWith("image/")) return null
        return SavedImageReference(
            id,
            value.string("url"),
            value.string("fileName"),
            mime,
            (value["fileSize"] as? JsonPrimitive)?.longOrNull,
            value.string("urlExpiresAt"),
            generationModel = value.string("generationModel"),
        )
    }

    private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private val mediaId = Regex("[a-zA-Z0-9_-]{1,128}")
    private val imageFunctions = setOf("generate_image", "edit_image", "layerize_image")
    private const val MAXIMUM_OUTPUTS = 4
}
