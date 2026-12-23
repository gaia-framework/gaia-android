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
    val coordinationVersion: Int? = null,
    val limits: AgentTeamLimits? = null,
) {
    val supportsCoordination get() = (coordinationVersion ?: 0) >= 1
    val supportsProjectCoordination get() = (coordinationVersion ?: 0) >= 2
}

@Serializable
data class AgentTeamPreset(
    val id: String,
    val name: String,
    val roles: List<AgentTeamRole>,
    val revision: Long,
    val strategy: String? = null,
    val strictRoles: Boolean = false,
    val tasks: List<AgentTeamTaskSpec> = emptyList(),
    val objective: String? = null,
    val projectId: String? = null,
    val shareKnowledge: Boolean = false,
)

@Serializable
data class AgentTeamRole(
    val key: String,
    val name: String,
    val assistantId: String? = null,
    val subagentId: String? = null,
    val bindingRevision: Long = 1,
    val fallbackModels: List<String> = emptyList(),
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
    val strategy: String? = null,
    val strictRoles: Boolean = false,
    val artifacts: List<AgentTeamArtifact> = emptyList(),
    val coordinationVersion: Int? = null,
    val knowledge: List<AgentTeamKnowledge> = emptyList(),
)

@Serializable
data class AgentTeamKnowledge(
    val rootRunId: String,
    val taskKey: String,
    val key: String,
    val text: String,
    val artifacts: List<AgentTeamKnowledgeArtifact> = emptyList(),
)

@Serializable
data class AgentTeamKnowledgeArtifact(
    val key: String,
    val version: Int,
    val title: String,
    val text: String,
)

@Serializable
data class AgentTeamArtifact(
    val key: String,
    val version: Int,
    val title: String,
    val text: String,
    val mediaIds: List<String> = emptyList(),
    val taskKey: String,
    val childRunId: String,
    val createdAt: String,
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
    val requiredFindings: List<String> = emptyList(),
    val requiredArtifacts: List<String> = emptyList(),
    val independentReview: Boolean = false,
    val resources: List<String> = emptyList(),
    val maxAttempts: Int? = null,
    val expectedResult: String? = null,
    val maxRequests: Int? = null,
    val resultSchema: AgentTeamResultSchema? = null,
    val readResources: List<String> = emptyList(),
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
    val role: String? = null,
    val acceptance: String? = null,
    val instructions: String? = null,
    val resultRef: String? = null,
    val resultTruncated: Boolean = false,
    val requirements: AgentTeamRequirements? = null,
    val model: String? = null,
    val fallbackReason: String? = null,
    val completedAt: Long? = null,
    val admittedAt: Long? = null,
)

@Serializable
data class AgentTeamResultProperty(
    val type: String,
)

@Serializable
data class AgentTeamResultSchema(
    val type: String,
    val properties: Map<String, AgentTeamResultProperty>,
    val required: List<String>,
)

@Serializable
data class AgentTeamRequirements(
    val requiredFindings: List<String> = emptyList(),
    val requiredArtifacts: List<String> = emptyList(),
    val independentReview: Boolean = false,
    val resources: List<String> = emptyList(),
    val maxAttempts: Int? = null,
    val expectedResult: String? = null,
    val maxRequests: Int? = null,
    val resultSchema: AgentTeamResultSchema? = null,
    val readResources: List<String> = emptyList(),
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
    val artifactKeys: List<String> = emptyList(),
    val artifactVersions: List<AgentTeamArtifactRef> = emptyList(),
)

@Serializable
data class AgentTeamArtifactRef(
    val key: String,
    val version: Int,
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
    val kind: String = "info",
    val replyTo: String? = null,
    val acknowledgedAt: String? = null,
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
    val requiredFindings: List<String> = emptyList(),
    val requiredArtifacts: List<String> = emptyList(),
    val independentReview: Boolean = false,
    val resources: List<String> = emptyList(),
    val maxAttempts: Int? = null,
    val expectedResult: String? = null,
    val maxRequests: Int? = null,
    val resultSchema: AgentTeamResultSchema? = null,
    val readResources: List<String> = emptyList(),
)

@Serializable
data class AgentTeamReceipt(
    val key: String,
    val revision: Long,
    val attempt: Int,
    val subagentId: String,
    val childRunId: String,
)
