package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunContentReconciliation

// A tool may be present in both a continuation snapshot and its durable history owner.
// Keep the live Run row as presentation owner after hydration; only projection is deduplicated.
internal fun reconcileToolOwners(rows: List<ChatTimelineRow>): List<ChatTimelineRow> {
    val identity = toolIdentityResolver(rows)
    val owners = mutableMapOf<String, String>()
    val payloads = mutableMapOf<String, RunContent>()
    rows.sortedBy { !it.key.startsWith("run:") }.forEach { row ->
        row.message.content.filter { it.type == "tool_invocation" }.forEach item@{ item ->
            val key = identity(item) ?: return@item
            owners.putIfAbsent(key, row.key)
            payloads[key] = payloads[key]?.let { RunContentReconciliation.merge(it, item) } ?: item
        }
    }
    return projectToolOwners(rows, owners, payloads, identity)
}

private fun toolIdentityResolver(rows: List<ChatTimelineRow>): (RunContent) -> String? {
    val aliases =
        rows
            .flatMap { it.message.content }
            .filter { it.type == "tool_invocation" && !it.contentItemId.isNullOrBlank() }
            .groupBy { it.contentItemId!! }
            .mapValues { (_, items) -> items.mapNotNull { it.toolInvocationId?.takeIf(String::isNotBlank) }.distinct().singleOrNull() }
    return { item ->
        if (item.toolInvocationId.isNullOrBlank()) {
            aliases[item.contentItemId]?.let { "tool:$it" }
                ?: RunContentReconciliation.identity(item)
        } else {
            RunContentReconciliation.identity(item)
        }
    }
}

private fun projectToolOwners(
    rows: List<ChatTimelineRow>,
    owners: Map<String, String>,
    payloads: Map<String, RunContent>,
    identity: (RunContent) -> String?,
) = rows.mapNotNull { row ->
    val rendered = mutableSetOf<String>()
    val content =
        row.message.content.mapNotNull { item ->
            if (item.type != "tool_invocation") {
                item
            } else {
                val key = identity(item)
                when {
                    key == null -> item
                    owners[key] == row.key && rendered.add(key) -> payloads[key]
                    else -> null
                }
            }
        }
    if (content.isEmpty() &&
        row.message.conversationSources.isEmpty() &&
        row.message.webSources
            ?.entries
            .isNullOrEmpty()
    ) {
        null
    } else {
        row.copy(message = row.message.copy(content = content))
    }
}
