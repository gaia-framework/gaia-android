package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class TeamTurnSummaryDto(
    val status: String,
    val tasks: Int,
    val accepted: Int,
    val attempts: Int,
)

@Serializable
data class TeamInspectionDto(
    val status: String,
    val tasks: Int,
    val accepted: Int,
    val attempts: Int,
    val partial: Boolean,
    val startedAt: String? = null,
    val finishedAt: String? = null,
    val peakConcurrentAttempts: Int? = null,
    val allowances: List<TeamAllowanceDto>,
    val assignments: List<InspectedAssignmentDto>,
    val messages: List<InspectedPeerMessageDto>,
)

@Serializable
data class TeamAllowanceDto(
    val resource: String,
    val limit: Long,
    val used: Long,
    val remaining: Long,
)

@Serializable
data class InspectedAssignmentDto(
    val key: String,
    val role: String,
    val state: String,
    val dependsOn: List<String>,
    val dependencyWaitMs: Long? = null,
    val attempts: List<InspectedAttemptDto>,
    val reviews: List<InspectedReviewDto>? = null,
)

@Serializable
data class InspectedReviewDto(
    val decision: String,
    val decidedAt: String,
    val actor: String,
    val attempt: Int? = null,
)

@Serializable
data class InspectedAttemptDto(
    val attempt: Int,
    val childRunId: String,
    val status: String,
    val admittedAt: String? = null,
    val completedAt: String? = null,
    val decision: String? = null,
    val decidedAt: String? = null,
    val reviewWaitMs: Long? = null,
    val approvalWaitMs: Long? = null,
    val pendingApproval: Boolean = false,
    val revisionRequested: Boolean,
    val worker: Int? = null,
    val role: String? = null,
)

@Serializable
data class InspectedPeerMessageDto(
    val senderRunId: String,
    val recipientRunId: String,
    val queuedAt: String,
    val retrievedAt: String? = null,
    val status: String,
)
