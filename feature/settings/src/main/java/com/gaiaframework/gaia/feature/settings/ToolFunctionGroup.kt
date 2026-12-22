package com.gaiaframework.gaia.feature.settings

import com.gaiaframework.gaia.core.model.ToolFunction

internal const val DESK_TOOL_QUERY = "Desk"

// An empty edit clears the initial search. Only null means the field is untouched.
internal fun toolQueryText(
    editedQuery: String?,
    initialQuery: String,
): String = editedQuery ?: initialQuery

// Only the untouched shortcut limits results. A typed search for Desk also matches desktop tools.
private fun String?.isDeskShortcut(initialQuery: String) = this == null && initialQuery == DESK_TOOL_QUERY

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
    editedQuery: String?,
    selectedOnly: Boolean,
    initialQuery: String = "",
): List<ToolFunctionGroup> {
    val search = toolQueryText(editedQuery, initialQuery).trim()
    val deskOnly = editedQuery.isDeskShortcut(initialQuery)
    return functions
        .distinctBy(ToolFunction::name)
        .groupBy { it.group.trim() }
        .toSortedMap()
        .mapNotNull { (group, tools) ->
            val visible =
                tools
                    .filter { tool ->
                        if (deskOnly && !tool.name.isDeskFunction()) return@filter false
                        (!selectedOnly || tool.name in selected) &&
                            listOf(
                                group,
                                toolGroupLabel(group),
                                tool.name,
                                toolLabel(tool.name),
                                tool.description,
                                if (tool.name.isDeskFunction()) DESK_TOOL_QUERY else "",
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
    editedQuery: String?,
    initialQuery: String = "",
): List<String> {
    if (editedQuery.isDeskShortcut(initialQuery)) return emptyList()
    val search = toolQueryText(editedQuery, initialQuery).trim()
    val available = functions.map(ToolFunction::name).toSet()
    return selected.distinct().filter { it !in available && it.contains(search, ignoreCase = true) }.sorted()
}

private val deskLabels =
    mapOf(
        "prepare_desk_mail" to "Prepare or revise email",
        "prepare_desk_action" to "Prepare mail, contact and file actions",
        "prepare_desk_item" to "Prepare private drafts, contacts and documents",
        "find_desk_items" to "Find Desk items",
        "track_mail_reply" to "Watch for an email reply",
        "schedule_mail_briefing" to "Schedule an inbox briefing",
        "list_mail_tracking" to "List follow-ups and briefings",
        "cancel_mail_tracking" to "Stop a follow-up or briefing",
    )

private fun String.isDeskFunction() =
    this in deskLabels || startsWith("gmail_") || (startsWith("outlook_") && !startsWith("outlook_calendar_"))

internal fun toolLabel(name: String): String =
    when (name) {
        "generate_image" -> "Image generation"
        "edit_image" -> "Image editing"
        else -> deskLabels[name] ?: readableToolName(name)
    }

internal fun toolGroupLabel(name: String): String = if (name == "github") "GitHub" else readableToolName(name)

private fun readableToolName(name: String): String =
    name
        .replace(Regex("([a-z0-9])([A-Z])")) { "${it.groupValues[1]} ${it.groupValues[2].lowercase()}" }
        .replace('_', ' ')
        .replaceFirstChar { it.titlecase() }
