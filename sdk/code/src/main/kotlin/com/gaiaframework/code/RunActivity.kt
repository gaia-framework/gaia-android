package com.gaiaframework.code

import com.gaiaframework.code.agents.AgentChange
import kotlinx.serialization.Serializable

/** Server-supplied activity for one turn. Counts are scoped to this run. */
@Serializable
data class RunActivity(
    val id: String,
    val startedAt: String,
    val status: String,
    val finishedAt: String? = null,
    val entries: List<RunEntry> = emptyList(),
    val omitted: Int = 0,
    val inputTokens: Long? = null,
    val outputTokens: Long? = null,
    val context: RunContext? = null,
    val agents: List<RunAgent> = emptyList(),
)

/** One delegated job. Its latest model request has an independent input budget. */
@Serializable
data class RunAgent(
    val id: String,
    val name: String,
    val task: String,
    val model: String,
    val status: String,
    val updatedAt: String,
    val summary: String? = null,
    val team: String? = null,
    val context: RunContext? = null,
    val workspace: String? = null,
    val changes: List<AgentChange> = emptyList(),
    val integration: String? = null,
)

/** Snapshot of the most recent model request, independent of the run's cumulative token counts. */
@Serializable
data class RunContext(
    val inputTokens: Long,
    val windowTokens: Long,
    val reservedOutputTokens: Long,
    val usableTokens: Long,
    val accuracy: String,
    val at: String,
)

@Serializable
data class RunEntry(
    val kind: String,
    val text: String,
    val at: String,
    val id: String? = null,
    val operation: String? = null,
    val state: String? = null,
    val path: String? = null,
    val command: String? = null,
    val additions: Int? = null,
    val deletions: Int? = null,
    val hasDetail: Boolean = false,
)

@Serializable
class ActivityDetail(
    val patch: String? = null,
    val output: String? = null,
    val truncated: Boolean,
)
