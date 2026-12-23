package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.model.InspectedAssignment
import com.gaiaframework.gaia.core.model.InspectedAttempt
import com.gaiaframework.gaia.core.model.InspectedPeerMessage
import com.gaiaframework.gaia.core.model.InspectedReview
import com.gaiaframework.gaia.core.model.TeamAllowance
import com.gaiaframework.gaia.core.model.TeamInspection
import com.gaiaframework.gaia.core.model.TeamTurnSummary
import com.gaiaframework.gaia.core.network.dto.InspectedAttemptDto
import com.gaiaframework.gaia.core.network.dto.InspectedReviewDto
import com.gaiaframework.gaia.core.network.dto.TeamInspectionDto
import com.gaiaframework.gaia.core.network.dto.TeamTurnSummaryDto
import java.time.Instant

internal fun TeamTurnSummaryDto.toInspectionModel() = TeamTurnSummary(status, tasks, accepted, attempts)

internal fun TeamInspectionDto.toInspectionModel() =
    TeamInspection(
        summary = TeamTurnSummary(status, tasks, accepted, attempts),
        partial = partial,
        startedAt = startedAt,
        finishedAt = finishedAt,
        peakConcurrentAttempts = peakConcurrentAttempts,
        allowances = allowances.map { TeamAllowance(it.resource, it.limit, it.used, it.remaining) },
        assignments =
            assignments.map {
                InspectedAssignment(
                    key = it.key,
                    role = it.role,
                    state = it.state,
                    dependsOn = it.dependsOn,
                    dependencyWaitMs = it.dependencyWaitMs,
                    attempts = it.attempts.map(InspectedAttemptDto::toModel),
                    reviews = it.reviews.orEmpty().orderedReviews(),
                )
            },
        messages = messages.map { InspectedPeerMessage(it.senderRunId, it.recipientRunId, it.queuedAt, it.retrievedAt, it.status) },
    )

// Keep the server order for tied timestamps, including multiple decisions for the same attempt.
private fun List<InspectedReviewDto>.orderedReviews() =
    sortedBy { runCatching { Instant.parse(it.decidedAt) }.getOrDefault(Instant.MAX) }
        .map { InspectedReview(it.decision, it.decidedAt, it.actor, it.attempt) }

private fun InspectedAttemptDto.toModel() =
    InspectedAttempt(
        attempt = attempt,
        childRunId = childRunId,
        status = status,
        admittedAt = admittedAt,
        completedAt = completedAt,
        decision = decision,
        decidedAt = decidedAt,
        reviewWaitMs = reviewWaitMs,
        approvalWaitMs = approvalWaitMs,
        pendingApproval = pendingApproval,
        revisionRequested = revisionRequested,
        worker = worker?.takeIf { it > 0 },
        role = role?.takeIf(String::isNotBlank),
    )
