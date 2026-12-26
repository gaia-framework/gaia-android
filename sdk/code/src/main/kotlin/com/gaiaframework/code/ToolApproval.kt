package com.gaiaframework.code

import kotlinx.serialization.Serializable

/** A single server proposal. A question or debugger permission cannot approve it. */
@Serializable
data class ToolApproval(
    val id: String,
    val summary: String,
    val createdAt: String,
    val tools: List<ProposedTool>,
) {
    val reviewable get() = tools.isNotEmpty() && tools.all { it.name.isNotBlank() && it.summary.isNotBlank() }
}

@Serializable
data class ProposedTool(
    val name: String,
    val summary: String,
    val detail: String? = null,
)

enum class ToolDecision(
    val wire: String,
) {
    APPROVE("approve"),
    REJECT("reject"),
}
