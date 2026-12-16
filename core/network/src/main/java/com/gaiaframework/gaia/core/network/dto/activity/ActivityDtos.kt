package com.gaiaframework.gaia.core.network.dto.activity

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class ActivityCountsDto(
    val needsYou: Int,
    val active: Int,
    val asOf: String,
    val partial: List<String> = emptyList(),
)

@Serializable
data class DelegationMetricsDto(
    val pendingNotifications: Long,
    val oldestPendingSeconds: Long,
    val retries: Long,
    val duplicateChangesBlocked: Long,
    val completed: Long,
    val failed: Long,
    val uncertain: Long,
)

@Serializable
data class DelegationCapabilitiesDto(
    val enabled: Boolean,
    val mode: String,
    val context: Boolean,
    val maxSteps: Int,
    val frozen: Boolean = false,
    val policyRevision: Long? = null,
    val workflows: Boolean = false,
    val reminders: Boolean = false,
    val drafts: Boolean = false,
    val selectedReminders: Boolean = false,
    val dailyChangeLimit: Int? = null,
    val dailyChangesUsed: Int? = null,
    val ownerDailyLimit: Int? = null,
    val contextAvailable: Boolean? = null,
    val contextAllowed: Boolean? = null,
    val releases: Boolean = false,
    val releaseActions: List<String> = emptyList(),
    val resolverAvailable: Boolean = false,
    val metrics: DelegationMetricsDto? = null,
)

@Serializable
data class DelegationPolicyDto(
    val frozen: Boolean,
    val revision: Long,
    val ownerDailyLimit: JsonElement? = null,
    val contextAllowed: Boolean? = null,
)

@Serializable
class AppointmentChoiceDto(
    val label: String,
    val title: String,
    val startsAt: String,
)

@Serializable
class AppointmentChoicesDto(
    val items: List<AppointmentChoiceDto>,
    val incomplete: Boolean,
)

@Serializable
data class ActivityPageDto(
    val items: List<ActivityItemDto>,
    val nextCursor: String? = null,
    val needsYou: Int,
    val active: Int,
    val asOf: String,
    val partial: List<String> = emptyList(),
)

@Serializable
data class ActivityItemDto(
    val id: String,
    val source: String,
    val sourceId: String,
    val title: String,
    val status: String,
    val detail: String,
    val updatedAt: String,
    val revision: Long,
    val needsYou: Boolean,
    val conversationId: String? = null,
    val projectId: String? = null,
    val assistantId: String? = null,
    val nextCheckAt: String? = null,
    val done: Int? = null,
    val total: Int? = null,
    val changeLimit: Int? = null,
    val changesUsed: Int? = null,
    val objective: String? = null,
    val permission: String? = null,
    val expiresAt: String? = null,
    val steps: List<AssignmentStepDto>? = null,
    val events: List<AssignmentEventDto> = emptyList(),
    val result: String? = null,
    val actions: List<String> = emptyList(),
    val replaces: ReferenceDto? = null,
    val goalId: String? = null,
)

@Serializable
data class AssignmentStepDto(
    val label: String,
    val kind: String,
    val status: String,
    val detail: String,
    val verifiedAt: String? = null,
    val version: Long? = null,
    val executionId: String? = null,
    val authorizedAt: String? = null,
    val dependsOn: List<Int>? = null,
    val patch: String? = null,
)

@Serializable
data class AssignmentEventDto(
    val at: String,
    val message: String,
)

@Serializable
data class ProposalRequestDto(
    val objective: String,
    val permission: String,
    val steps: List<String>,
    val expiresAt: String? = null,
    val projectId: String? = null,
    val assistantId: String? = null,
    val goalId: String? = null,
    val replaces: ReferenceDto? = null,
    val changeLimit: Int? = null,
)

@Serializable
data class StartAssignmentDto(
    val proposalId: String,
    val revision: Long,
    val requestId: String,
)

@Serializable
data class AssignmentCommandDto(
    val command: String,
    val revision: Long,
    val requestId: String,
)

@Serializable
data class HandoffDto(
    val code: String,
    val expiresAt: String,
)

@Serializable
data class CreateHandoffDto(
    val assignmentId: String,
)

@Serializable
class HandoffCodeDto(
    val code: String,
)

@Serializable
data class RevokeHandoffDto(
    val revoked: Boolean,
)

@Serializable
data class ReferenceDto(
    val id: String,
    val revision: Long,
)

@Serializable
data class SelectionRequestDto(
    val deviceSessionId: String,
    val sequence: Long,
    val observedAt: String,
    val purpose: String,
    val projectId: String? = null,
    val assistantId: String? = null,
    val assignmentId: String? = null,
    val revision: Long? = null,
    val url: String? = null,
) {
    override fun toString() = "SelectionRequestDto(redacted)"
}

@Serializable
class SelectionDto(
    val selectionId: String,
    val expiresAt: String,
    val title: String,
)

@Serializable
class SelectionReceiptDto(
    val deviceSessionId: String,
    val selectionId: String,
    val projectId: String? = null,
    val assistantId: String? = null,
)

@Serializable
data class SelectedPlanDto(
    val steps: List<String>,
    val objective: String? = null,
)

@Serializable
data class ClearSelectionDto(
    val cleared: Boolean,
)
