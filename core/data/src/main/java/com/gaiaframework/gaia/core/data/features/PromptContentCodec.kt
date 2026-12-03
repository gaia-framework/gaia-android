package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.data.mapping.jsonObject
import com.gaiaframework.gaia.core.data.mapping.jsonString
import com.gaiaframework.gaia.core.data.mapping.string
import com.gaiaframework.gaia.core.model.PromptTemplateSyntax
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal object PromptContentCodec {
    fun encode(template: String): JsonArray {
        val pieces = mutableListOf<JsonElement>()
        var cursor = 0
        PromptTemplateSyntax.validReferences(template).forEach { reference ->
            if (reference.range.first > cursor) pieces += textPiece(template.substring(cursor, reference.range.first))
            pieces += variablePiece(reference.name)
            cursor = reference.range.last + 1
        }
        if (cursor < template.length) pieces += textPiece(template.substring(cursor))
        if (pieces.isEmpty()) pieces += textPiece("")
        return JsonArray(pieces)
    }

    fun decode(value: JsonElement?): String =
        (value as? JsonArray).orEmpty().joinToString(separator = "") { element ->
            val piece = element as? JsonObject ?: return@joinToString ""
            when (piece.string("type")) {
                "text" -> piece.string("text").orEmpty()
                "input_variable" -> "{{${piece.string("name").orEmpty()}}}"
                else -> ""
            }
        }

    fun variables(template: String): List<String> = PromptTemplateSyntax.variables(template)

    private fun textPiece(value: String): JsonObject =
        jsonObject("type" to jsonString("text"), "text" to jsonString(value))

    private fun variablePiece(name: String): JsonObject =
        jsonObject("type" to jsonString("input_variable"), "name" to jsonString(name))
}
