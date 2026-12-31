package com.gaiaframework.code.agents

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Public, chronological messages for one assignment. Cursors are opaque and scoped to that assignment. */
@Serializable
data class AgentTranscript(
    val messages: List<AgentMessage>,
    val before: String? = null,
)

@Serializable
data class AgentMessage(
    val id: String,
    val role: AgentRole,
    val text: String,
    val at: String,
)

@Serializable
enum class AgentRole {
    @SerialName("lead")
    LEAD,

    @SerialName("assistant")
    ASSISTANT,

    @SerialName("tool")
    TOOL,

    @SerialName("status")
    STATUS,
}

/** Relative paths in a worker checkout. A separate worktree can contain a different revision. */
@Serializable
data class AgentChange(
    val path: String,
    val additions: Int,
    val deletions: Int,
)
