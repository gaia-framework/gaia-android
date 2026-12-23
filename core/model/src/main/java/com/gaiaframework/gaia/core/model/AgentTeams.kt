package com.gaiaframework.gaia.core.model

import kotlinx.serialization.Serializable

/** Presence means a team was explicitly selected. An empty choice lets the lead plan roles. */
data class TeamChoice(
    val presetId: String? = null,
)

@Serializable
data class AgentTeamCatalog(
    val enabled: Boolean,
    val messaging: Boolean = false,
    val presets: List<AgentTeamPreset> = emptyList(),
    val limits: AgentTeamLimits? = null,
)

@Serializable
data class AgentTeamPreset(
    val id: String,
    val name: String,
    val roles: List<AgentTeamRole>,
    val revision: Long,
)

@Serializable
data class AgentTeamRole(
    val key: String,
    val name: String,
    val assistantId: String? = null,
    val subagentId: String? = null,
    val bindingRevision: Long = 1,
)

@Serializable
data class AgentTeamSummary(
    val objective: String,
    val revision: Long,
    val status: String,
)

@Serializable
data class AgentTeam(
    val rootRunId: String,
    val objective: String,
    val revision: Long,
    val status: String,
    val roles: List<AgentTeamRole>,
    val tasks: List<AgentTeamTask>,
    val sequence: Long,
    val notes: List<AgentTeamNote> = emptyList(),
    val limits: AgentTeamLimits? = null,
)

@Serializable
data class AgentTeamLimits(
    val maxTasks: Int,
    val maxDependencies: Int,
    val maxAttempts: Int,
    val messaging: Boolean,
    val maxNotes: Int,
)

@Serializable
data class AgentTeamTask(
    val key: String,
    val role: String,
    val instructions: String,
    val acceptance: String,
    val dependsOn: List<String>,
    val revision: Long,
    val state: String,
    val allowMessages: Boolean = false,
    val reason: String? = null,
    val attempts: List<AgentTeamAttempt> = emptyList(),
    val findings: List<AgentTeamFinding> = emptyList(),
)

@Serializable
data class AgentTeamAttempt(
    val attempt: Int,
    val subagentId: String,
    val childRunId: String,
    val status: String,
    val result: String? = null,
    val inputs: List<AgentTeamInput> = emptyList(),
    val decision: String? = null,
    val reason: String? = null,
)

@Serializable
data class AgentTeamInput(
    val taskKey: String,
    val revision: Long,
    val findingKey: String,
)

@Serializable
data class AgentTeamFinding(
    val key: String,
    val text: String,
    val mediaIds: List<String> = emptyList(),
)

@Serializable
data class AgentTeamNote(
    val id: String,
    val from: String,
    val to: String,
    val text: String,
    val createdAt: String,
    val deliveredAt: String? = null,
    val senderRunId: String? = null,
    val recipientRunId: String? = null,
)

@Serializable
data class AgentTeamEvent(
    val sequence: Long,
    val revision: Long,
    val kind: String,
    val actor: String,
    val createdAt: String,
    val taskKey: String? = null,
    val reason: String? = null,
    val childRunId: String? = null,
    val attempt: Int? = null,
)

@Serializable
data class AgentTeamEvents(
    val items: List<AgentTeamEvent>,
    val nextCursor: Long? = null,
)

@Serializable
data class AgentTeamTaskSpec(
    val key: String,
    val role: String,
    val instructions: String,
    val acceptance: String,
    val dependsOn: List<String>,
    val allowMessages: Boolean = false,
)

@Serializable
data class AgentTeamReceipt(
    val key: String,
    val revision: Long,
    val attempt: Int,
    val subagentId: String,
    val childRunId: String,
)
