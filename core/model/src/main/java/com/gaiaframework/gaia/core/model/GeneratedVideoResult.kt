package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A generated video uses its saved media ID, so playback can refresh its delivery URL. */
fun RunContent.generatedVideoIds(): List<String> {
    if (status != "completed" || functionName != "generate_video") return emptyList()
    val outer = displayResult as? JsonObject ?: return emptyList()
    val result = outer["value"] as? JsonObject ?: outer
    return (result["videos"] as? JsonArray)
        .orEmpty()
        .mapNotNull(::savedVideoId)
        .distinct()
}

private fun savedVideoId(entry: JsonElement): String? {
    val video = entry as? JsonObject ?: return null

    fun field(name: String) = (video[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
    if (field("type")?.let { it != "video" } == true || field("mimeType")?.startsWith("video/") == false) return null
    return field("mediaId")?.takeIf(String::isNotBlank)
}
