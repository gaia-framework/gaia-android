package com.gaiaframework.gaia.core.network.dto

import com.gaiaframework.gaia.core.model.AgentTeamSummary
import com.gaiaframework.gaia.core.model.TeamChoice
import kotlinx.serialization.Serializable

@Serializable
data class DelegationDto(
    val enabled: Boolean,
    val mode: String? = null,
    val teamId: String? = null,
) {
    fun teamChoice(): TeamChoice? = if (enabled && mode == "team") TeamChoice(teamId) else null
}

fun delegationDto(
    enabled: Boolean,
    team: TeamChoice?,
): DelegationDto = if (enabled && team != null) DelegationDto(true, "team", team.presetId) else DelegationDto(enabled)

@Serializable
data class UpdateDelegationDto(
    val delegation: DelegationDto,
)

@Serializable
data class SubagentDto(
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
    val reports: List<SubagentProgressReportDto> = emptyList(),
    val name: String? = null,
)

@Serializable
data class SubagentListDto(
    val subagents: List<SubagentDto> = emptyList(),
    val nextCursor: String? = null,
    val team: AgentTeamSummary? = null,
    val teamMode: Boolean = false,
)

@Serializable
data class SubagentRunListDto(
    val runs: List<RunDto> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
data class SpawnSubagentDto(
    val name: String,
    val task: String,
    val assistantId: String? = null,
)

@Serializable
data class SubagentFollowUpDto(
    val content: List<RunContentDto>,
    val parentRunId: String? = null,
)

@Serializable
data class SubagentProgressReportDto(
    val id: String,
    val subagentId: String,
    val childRunId: String,
    val parentRunId: String,
    val sequence: Long,
    val message: String,
    val createdAt: String,
)
