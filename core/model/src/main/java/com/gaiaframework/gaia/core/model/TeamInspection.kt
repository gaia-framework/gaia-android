package com.gaiaframework.gaia.core.model

data class TeamTurnSummary(
    val status: String,
    val tasks: Int,
    val accepted: Int,
    val attempts: Int,
)

data class TeamInspection(
    val summary: TeamTurnSummary,
    val partial: Boolean,
    val startedAt: String?,
    val finishedAt: String?,
    val peakConcurrentAttempts: Int?,
    val allowances: List<TeamAllowance>,
    val assignments: List<InspectedAssignment>,
    val messages: List<InspectedPeerMessage>,
)

data class TeamAllowance(
    val resource: String,
    val limit: Long,
    val used: Long,
    val remaining: Long,
)

data class InspectedAssignment(
    val key: String,
    val role: String,
    val state: String,
    val dependsOn: List<String>,
    val dependencyWaitMs: Long?,
    val attempts: List<InspectedAttempt>,
    val reviews: List<InspectedReview> = emptyList(),
)

data class InspectedReview(
    val decision: String,
    val decidedAt: String,
    val actor: String,
    val attempt: Int? = null,
)

data class InspectedAttempt(
    val attempt: Int,
    val childRunId: String,
    val status: String,
    val admittedAt: String?,
    val completedAt: String?,
    val decision: String?,
    val decidedAt: String?,
    val reviewWaitMs: Long?,
    val approvalWaitMs: Long?,
    val pendingApproval: Boolean,
    val revisionRequested: Boolean,
    val worker: Int? = null,
    val role: String? = null,
)

data class InspectedPeerMessage(
    val senderRunId: String,
    val recipientRunId: String,
    val queuedAt: String,
    val retrievedAt: String?,
    val status: String,
)
