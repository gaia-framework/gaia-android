package com.gaiaframework.gaia.feature.chats.answers

import com.gaiaframework.gaia.core.model.RunContent
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal val layouts = setOf("column", "row", "grid", "card", "tabs", "accordion")
internal val controls = setOf("slider", "input", "checkbox", "options", "select", "date")
internal val charts = setOf("bars", "pie", "line")
internal val connected = setOf("tasks", "workflows", "devices", "approvals", "image", "media", "button")
private val needsItems = charts + setOf("quiz", "checklist", "options", "select", "table", "timeline", "diagram")
private val kinds =
    layouts + controls + needsItems + connected +
        setOf("metric", "progress", "heading", "text", "markdown", "badge", "divider", "icon")
private val reserved =
    setOf(
        "root",
        "prototype",
        "constructor",
        "toString",
        "toLocaleString",
        "valueOf",
        "hasOwnProperty",
        "isPrototypeOf",
        "propertyIsEnumerable",
    )
private val name = Regex("[A-Za-z][A-Za-z0-9_]{0,39}")
internal val reference = Regex("""\{([A-Za-z][A-Za-z0-9_]{0,39})\}""")

internal data class AnswerItem(
    val label: String,
    val value: String,
    val detail: String,
) {
    fun line() = listOf(label, value, detail).filter(String::isNotBlank).joinToString(" — ")
}

internal data class Block(
    val id: String,
    val kind: String,
    val label: String,
    val value: String = "",
    val items: List<AnswerItem> = emptyList(),
    val parent: String = "",
) {
    val persists get() = kind in setOf("slider", "checkbox", "checklist", "select", "options")
}

internal data class Document(
    val title: String,
    val nodes: List<Block>,
    val revises: Boolean,
    val bytes: Int,
    val legacy: Boolean,
) {
    val count = nodes.sumOf { it.items.size }
    val independent: Boolean
        get() {
            val ids = nodes.map { it.id }.toSet()

            fun local(text: String) = reference.findAll(text).all { it.groupValues[1] in ids }
            return nodes.all { node ->
                local(node.label) &&
                    local(node.value) &&
                    node.items.all { local(it.label) && local(it.value) && local(it.detail) }
            }
        }
}

private fun JsonElement?.record(vararg fields: String): JsonObject {
    require(this is JsonObject && size == fields.size && keys.containsAll(fields.toList()))
    return this
}

private fun JsonElement?.list(range: IntRange): JsonArray {
    require(this is JsonArray && size in range)
    return this
}

private fun JsonObject.string(
    key: String,
    limit: Int,
    trim: Boolean = false,
    required: Boolean = false,
): String {
    val raw = get(key)
    require(raw is JsonPrimitive && raw.isString && raw.content.length <= 700)
    val value = if (trim) raw.content.trim() else raw.content
    require(value.length <= limit && (!required || value.isNotEmpty()))
    return value
}

private fun JsonElement.item(legacy: Boolean): AnswerItem {
    val obj = record("label", "value", "detail")
    return AnswerItem(
        obj.string("label", if (legacy) 100 else 140, legacy, required = true),
        obj.string("value", if (legacy) 48 else 180, legacy),
        obj.string("detail", if (legacy) 180 else 360, legacy),
    )
}

private fun legacyBlock(
    index: Int,
    entry: JsonElement,
): Block {
    val node = entry.record("heading", "kind", "items")
    val kind = node.string("kind", 20)
    val items = node["items"].list(2..8).map { it.item(true) }
    require(items.all { it.validFor(kind) })
    return Block("section$index", kind, node.string("heading", 90, trim = true, required = true), items = items)
}

private fun AnswerItem.validFor(kind: String) =
    when (kind) {
        "bars" -> value.matches(Regex("""\d+(?:\.\d+)?""")) && value.toDoubleOrNull()?.isFinite() == true
        "comparison" -> value.isNotEmpty() && detail.isNotEmpty()
        "checklist" -> value.isEmpty()
        "quiz" -> value.isEmpty() && detail.isNotEmpty()
        else -> false
    }

private fun JsonElement.block(): Block {
    val node = record("id", "parent", "kind", "label", "value", "items")
    val id = node.string("id", 40)
    val kind = node.string("kind", 20)
    val value = node.string("value", 700)
    val items = node["items"].list(0..16).map { it.item(false) }
    require(id.matches(name) && id !in reserved && kind in kinds)
    if (kind in needsItems || (kind == "button" && value == "create_tasks")) require(items.isNotEmpty())
    if (kind == "slider") sliderSpec(value)
    return Block(id, kind, node.string("label", 140), value, items, node.string("parent", 40))
}

private fun JsonArray.tree(): List<Block> {
    val depths = mutableMapOf("" to 0)
    val seen = mutableSetOf<String>()
    var count = 0
    return map { entry ->
        val node = entry.block()
        val depth = requireNotNull(depths[node.parent])
        count += node.items.size
        require(depth < 6 && seen.add(node.id) && count <= 130)
        if (node.kind in layouts) depths[node.id] = depth + 1
        node
    }
}

// Never serialize an untrusted recursive tree to measure it. Walk only the exact, bounded schema first.
internal fun RunContent.parseDocument(): Document? =
    try {
        require(pendingApproval == null)
        val result = requireNotNull(displayResult as? JsonObject)
        for (field in listOf("collapsed", "redactions")) if (field in result) result[field].list(0..0)
        val doc = requireNotNull(result["value"] as? JsonObject)
        val title = doc.string("title", 90, trim = true, required = true)
        val legacy = doc["version"] == JsonPrimitive(1)
        val revises = "revises" in doc
        val nodes =
            if (legacy) {
                doc.record("version", "title", "sections")
                doc["sections"].list(1..4).mapIndexed(::legacyBlock).also { require(it.sumOf { node -> node.items.size } <= 24) }
            } else {
                require(doc["version"] == JsonPrimitive(2))
                if (revises) {
                    doc.record("version", "title", "nodes", "revises")
                    require(doc.string("revises", 8) == "previous")
                } else {
                    doc.record("version", "title", "nodes")
                }
                doc["nodes"].list(1..48).tree()
            }
        val bytes = doc.toString().toByteArray().size
        require(bytes <= (if (legacy) 10 else 24) * 1024)
        Document(title, nodes, revises, bytes, legacy)
    } catch (_: IllegalArgumentException) {
        null
    }
