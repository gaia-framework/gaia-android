package com.gaiaframework.gaia.core.network.dto

import com.gaiaframework.gaia.core.model.AgentTeamFinding
import com.gaiaframework.gaia.core.model.AgentTeamInput
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamTaskSpec
import kotlinx.serialization.Serializable

@Serializable
data class TeamPresetDto(
    val name: String,
    val roles: List<AgentTeamRole>,
    val expectedRevision: Long? = null,
    val strategy: String? = null,
    val strictRoles: Boolean = false,
    val tasks: List<AgentTeamTaskSpec> = emptyList(),
    val objective: String? = null,
    val projectId: String? = null,
    val shareKnowledge: Boolean = false,
)

@Serializable
data class TeamPlanDto(
    val objective: String,
    val roles: List<AgentTeamRole>,
    val tasks: List<AgentTeamTaskSpec>,
    val strategy: String? = null,
)

@Serializable
data class TeamEditDto(
    val expectedRevision: Long,
    val roles: List<AgentTeamRole>? = null,
    val tasks: List<AgentTeamTaskSpec>? = null,
    val strategy: String? = null,
)

@Serializable
data class TeamAssignmentDto(
    val expectedTaskRevision: Long,
    val expectedBindingRevision: Long,
    val inputs: List<AgentTeamInput>,
)

@Serializable
data class TeamDecisionDto(
    val expectedTaskRevision: Long,
    val decision: String,
    val reason: String,
    val attempt: Int? = null,
    val childRunId: String? = null,
    val findings: List<AgentTeamFinding> = emptyList(),
    val instructions: String? = null,
)
