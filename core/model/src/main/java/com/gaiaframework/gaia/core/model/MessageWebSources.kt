package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

data class MessageWebSource(
    val sourceRef: String,
    val toolInvocationId: String,
    val url: String,
    val title: String?,
    val observedKind: String,
    val observedAt: String,
    val citedInAnswer: Boolean,
    val faviconUrl: String? = null,
)

/** Server-observed metadata, kept only in memory alongside its canonical answer. */
data class MessageWebSources(
    val version: Int,
    val entries: List<MessageWebSource>,
) {
    companion object {
        fun fromJson(element: JsonElement?): MessageWebSources? {
            val value = element as? JsonObject ?: return null
            val version = (value["version"] as? JsonPrimitive)?.intOrNull

            if (version != 1) return null

            val entries = value["entries"] as? JsonArray ?: return null

            return MessageWebSources(version, entries.mapNotNull(::source))
        }

        private fun source(element: JsonElement): MessageWebSource? = (element as? JsonObject)?.let(::sourceObject)

        private fun sourceObject(value: JsonObject): MessageWebSource? {
            val kind = value.string("observedKind")

            if (kind !in setOf("search_result", "extracted_page")) return null

            val fields = listOf("sourceRef", "toolInvocationId", "url", "observedAt").associateWith { value.string(it) }

            if (fields.values.any { it == null }) return null

            val required = fields.mapValues { requireNotNull(it.value) }
            val cited = (value["citedInAnswer"] as? JsonPrimitive)?.booleanOrNull ?: return null

            return MessageWebSource(
                sourceRef = required.getValue("sourceRef"),
                toolInvocationId = required.getValue("toolInvocationId"),
                url = required.getValue("url"),
                title = value.string("title"),
                observedKind = requireNotNull(kind),
                observedAt = required.getValue("observedAt"),
                citedInAnswer = cited,
                faviconUrl = value.string("faviconUrl"),
            )
        }

        private fun JsonObject.string(key: String): String? =
            (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf(String::isNotBlank)
    }
}
