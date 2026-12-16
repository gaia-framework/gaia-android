package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Generated media uses its saved ID so playback can refresh the delivery URL. */
fun RunContent.generatedVideoIds(): List<String> = savedMediaIds("generate_video", "videos", "video")

fun RunContent.generatedMusicIds(): List<String> = savedMediaIds("generate_music", "audio", "audio")

private fun RunContent.savedMediaIds(
    tool: String,
    field: String,
    kind: String,
): List<String> {
    if (status != "completed" || functionName != tool) return emptyList()
    val outer = displayResult as? JsonObject ?: return emptyList()
    val result = outer["value"] as? JsonObject ?: outer
    return (result[field] as? JsonArray)
        .orEmpty()
        .mapNotNull { savedMediaId(it, kind) }
        .distinct()
}

private fun savedMediaId(
    entry: JsonElement,
    kind: String,
): String? {
    val media = entry as? JsonObject ?: return null

    fun field(name: String) = (media[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
    if (field("type")?.let { it != kind } == true || field("mimeType")?.startsWith("$kind/") == false) return null
    return field("mediaId")?.takeIf(String::isNotBlank)
}
