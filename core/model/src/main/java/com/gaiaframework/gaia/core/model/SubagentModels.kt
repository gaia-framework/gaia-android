package com.gaiaframework.gaia.core.model

data class Subagent(
    val id: String,
    val parentRunId: String,
    val rootRunId: String,
    val conversationId: String,
    val state: String,
    val revision: Long,
    val currentRunId: String? = null,
    val latestRunId: String? = null,
    val assistantId: String? = null,
    val model: String? = null,
    val instructions: String? = null,
    val sharedContext: String? = null,
    val task: String? = null,
    val latestUpdate: String? = null,
    val currentRunStatus: String? = null,
    val latestRunStatus: String? = null,
    val createdAt: String? = null,
    val lastActivityAt: String? = null,
    val closedAt: String? = null,
    val assignment: String? = null,
    val currentRunStatusDetail: String? = null,
    val latestRunStatusDetail: String? = null,
    val parentConversationId: String? = null,
    val reports: List<SubagentProgressReport> = emptyList(),
    val name: String? = null,
) {
    val needsApprovalReview: Boolean get() =
        state == "open" &&
            currentRunId != null &&
            when (currentRunStatus) {
                "running" -> currentRunStatusDetail == "waiting_for_approval"
                "waiting_for_approval" -> true
                else -> false
            }
}

data class SubagentPage(
    val items: List<Subagent>,
    val nextCursor: String? = null,
    val team: AgentTeamSummary? = null,
    val teamMode: Boolean = false,
)

data class SubagentRunPage(
    val items: List<Run>,
    val nextCursor: String? = null,
)

data class SubagentProgressReport(
    val id: String,
    val subagentId: String,
    val childRunId: String,
    val parentRunId: String,
    val sequence: Long,
    val message: String,
    val createdAt: String,
)
