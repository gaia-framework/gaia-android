package com.gaiaframework.gaia.feature.settings

import com.gaiaframework.gaia.core.model.ToolFunction

internal data class ToolFunctionGroup(
    val id: String,
    val functions: List<ToolFunction>,
    val selectedCount: Int,
    val totalCount: Int,
)

/** Filtering changes presentation only; saved selections, including unavailable IDs, stay in the host draft. */
internal fun toolFunctionGroups(
    functions: List<ToolFunction>,
    selected: List<String>,
    query: String,
    selectedOnly: Boolean,
): List<ToolFunctionGroup> {
    val search = query.trim()
    return functions
        .distinctBy(ToolFunction::name)
        .groupBy { it.group.trim() }
        .toSortedMap()
        .mapNotNull { (group, tools) ->
            val visible =
                tools
                    .filter { tool ->
                        (!selectedOnly || tool.name in selected) &&
                            listOf(
                                group,
                                toolGroupLabel(group),
                                tool.name,
                                toolLabel(tool.name),
                                tool.description,
                            ).any { it.contains(search, ignoreCase = true) }
                    }.sortedBy { toolLabel(it.name).lowercase() }
            visible.takeIf { it.isNotEmpty() }?.let {
                ToolFunctionGroup(group, it, tools.count { tool -> tool.name in selected }, tools.size)
            }
        }
}

internal fun unavailableToolFunctions(
    functions: List<ToolFunction>,
    selected: List<String>,
    query: String,
): List<String> {
    val available = functions.map(ToolFunction::name).toSet()
    return selected.distinct().filter { it !in available && it.contains(query.trim(), ignoreCase = true) }.sorted()
}

internal fun toolLabel(name: String): String =
    when (name) {
        "generate_image" -> "Image generation"
        "edit_image" -> "Image editing"
        else -> readableToolName(name)
    }

internal fun toolGroupLabel(name: String): String = if (name == "github") "GitHub" else readableToolName(name)

private fun readableToolName(name: String): String =
    name
        .replace(Regex("([a-z0-9])([A-Z])")) { "${it.groupValues[1]} ${it.groupValues[2].lowercase()}" }
        .replace('_', ' ')
        .replaceFirstChar { it.titlecase() }
