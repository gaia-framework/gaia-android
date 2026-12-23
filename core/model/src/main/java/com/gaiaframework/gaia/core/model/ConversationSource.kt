package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class ConversationSource(
    val conversationId: String,
    val messageId: String,
    val title: String,
    val timestamp: String? = null,
) {
    companion object {
        fun fromJson(value: JsonElement?): List<ConversationSource> =
            (value as? JsonArray)
                .orEmpty()
                .mapNotNull { item ->
                    val fields = item as? JsonObject ?: return@mapNotNull null
                    ConversationSource(
                        fields.field("conversationId")?.takeIf(::safeId) ?: return@mapNotNull null,
                        fields.field("messageId")?.takeIf(::safeId) ?: return@mapNotNull null,
                        fields.field("title")?.take(200) ?: return@mapNotNull null,
                        fields.field("timestamp"),
                    )
                }.distinctBy { it.conversationId to it.messageId }

        private fun safeId(value: String): Boolean = value.length <= 256 && value.all { it.isLetterOrDigit() || it in "-_:" }

        private fun JsonObject.field(key: String): String? =
            (get(key) as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.trim()
                ?.takeIf(String::isNotBlank)
    }
}

data class SourcePreview(
    val source: ConversationSource,
    val loading: Boolean = true,
    val message: ConversationMessage? = null,
)
