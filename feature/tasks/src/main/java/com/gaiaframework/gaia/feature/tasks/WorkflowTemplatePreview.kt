package com.gaiaframework.gaia.feature.tasks

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val MAX_SLOTS = 512
private const val MAX_SAFE_VERSION = 9_007_199_254_740_991L

internal data class WorkflowTemplatePreview(
    val name: String,
    val steps: Int,
    val slots: List<TemplateSlot>,
)

internal data class TemplateSlot(
    val id: String,
    val label: String,
    val type: String,
) {
    fun parse(text: String): JsonElement? {
        if (text.isBlank()) return null
        return when (type) {
            "string" -> JsonPrimitive(text)
            "number" ->
                text
                    .trim()
                    .toLongOrNull()
                    ?.takeIf { it in 1L..MAX_SAFE_VERSION }
                    ?.let { JsonPrimitive(it) }
            "json" -> runCatching { Json.parseToJsonElement(text) }.getOrNull()
            else -> null
        }
    }
}

// Preview only. The server checks the complete graph and verifies each slot against its declared path.
internal fun previewWorkflowTemplate(source: String): Result<WorkflowTemplatePreview> =
    runCatching {
        val template = WorkflowGraphEditor.parse(source)
        require(template.textValue("format") == "gaia.workflow.template")
        require(template.getValue("formatVersion") == JsonPrimitive(1))
        val nodes =
            template
                .getValue("definition")
                .jsonObject
                .getValue("nodes")
                .jsonArray
        val replacements = template.getValue("slots").jsonArray
        require(replacements.size <= MAX_SLOTS)
        val slots =
            replacements.map {
                val slot = it.jsonObject
                val type = slot.textValue("type")
                require(type in setOf("string", "number", "json"))
                TemplateSlot(slot.textValue("id"), slot.textValue("label"), type)
            }
        require(slots.distinctBy { it.id }.size == slots.size)
        WorkflowTemplatePreview(template.textValue("name"), nodes.size, slots)
    }

private fun JsonObject.textValue(key: String): String {
    val value = getValue(key).jsonPrimitive
    require(value.isString && value.content.isNotBlank())
    return value.content
}
