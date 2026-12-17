package com.gaiaframework.gaia.core.data.features.activity

import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityIssue
import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.domain.features.BriefingRepository
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.ActivityCounts
import com.gaiaframework.gaia.core.model.activity.ActivityHandoff
import com.gaiaframework.gaia.core.model.activity.ActivitySection
import com.gaiaframework.gaia.core.model.activity.ActivitySelection
import com.gaiaframework.gaia.core.model.activity.AdviceExample
import com.gaiaframework.gaia.core.model.activity.AdviceSource
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.AssignmentCommand
import com.gaiaframework.gaia.core.model.activity.AssignmentDraft
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.DelegationCapabilities
import com.gaiaframework.gaia.core.model.activity.DelegationMetrics
import com.gaiaframework.gaia.core.model.activity.OutcomeAdvice
import com.gaiaframework.gaia.core.model.activity.SelectedPlan
import com.gaiaframework.gaia.core.model.activity.SelectionSignal
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.network.ActivityApi
import com.gaiaframework.gaia.core.network.dto.activity.AdviceRequestDto
import com.gaiaframework.gaia.core.network.dto.activity.AssignmentCommandDto
import com.gaiaframework.gaia.core.network.dto.activity.CreateHandoffDto
import com.gaiaframework.gaia.core.network.dto.activity.DelegationCapabilitiesDto
import com.gaiaframework.gaia.core.network.dto.activity.DelegationPolicyDto
import com.gaiaframework.gaia.core.network.dto.activity.HandoffCodeDto
import com.gaiaframework.gaia.core.network.dto.activity.ProposalRequestDto
import com.gaiaframework.gaia.core.network.dto.activity.ReferenceDto
import com.gaiaframework.gaia.core.network.dto.activity.SelectionReceiptDto
import com.gaiaframework.gaia.core.network.dto.activity.SelectionRequestDto
import com.gaiaframework.gaia.core.network.dto.activity.StartAssignmentDto
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject

class NetworkActivityRepository
    @Inject
    constructor(
        private val api: ActivityApi,
    ) : ActivityRepository,
        BriefingRepository by NetworkBriefingRepository(api) {
        override suspend fun capabilities() =
            request(discovery = true) {
                api.capabilities().toCapabilities()
            }

        override suspend fun policy(
            frozen: Boolean,
            revision: Long,
        ) = request { api.policy(DelegationPolicyDto(frozen, revision)).toCapabilities() }

        override suspend fun appointments() = request(discovery = true) { api.appointments().toChoices() }

        override suspend fun limits(
            policy: DelegationCapabilities,
            ownerDailyLimit: Int?,
            contextAllowed: Boolean?,
        ) = request {
            val revision = policy.policyRevision ?: throw ActivityFailure(ActivityIssue.Unsupported)
            // Omitted fields leave the policy intact. JSON null explicitly resets an owner override.
            val limit =
                when {
                    policy.ownerDailyLimit == ownerDailyLimit -> null
                    ownerDailyLimit == null -> JsonNull
                    else -> JsonPrimitive(ownerDailyLimit)
                }
            val allow = contextAllowed?.takeIf { it != policy.contextAllowed }
            api.policy(DelegationPolicyDto(policy.frozen, revision, limit, allow)).toCapabilities()
        }

        override suspend fun summary() =
            request(discovery = true) {
                with(api.summary()) { ActivityCounts(needsYou, active, asOf, partial) }
            }

        override suspend fun list(
            section: ActivitySection,
            cursor: String?,
        ) = request(discovery = true) { api.list(section.name.lowercase(), cursor).toPage() }

        override suspend fun assignment(id: String) = request { api.assignment(id).toAssignment(id) }

        override suspend fun propose(draft: AssignmentDraft) =
            request {
                with(draft) {
                    api
                        .propose(
                            ProposalRequestDto(
                                objective,
                                permission.name.lowercase(),
                                steps,
                                expiresAt,
                                projectId,
                                assistantId,
                                goalId,
                                replaces?.let { ReferenceDto(it.id, it.revision) },
                                changeLimit,
                            ),
                        ).toAssignment()
                        .also {
                            if (changeLimit != null && changeLimit != it.item.changeLimit) throw ActivityFailure(ActivityIssue.Unsupported)
                        }
                }
            }

        override suspend fun start(
            proposal: Assignment,
            requestId: String,
        ) = request {
            if (!proposal.canStart) throw ActivityFailure(ActivityIssue.Conflict)
            api.start(StartAssignmentDto(proposal.item.sourceId, proposal.item.revision, requestId)).toAssignment()
        }

        override suspend fun command(
            assignment: Assignment,
            command: AssignmentCommand,
            requestId: String,
        ) = request {
            if (command !in assignment.actions) throw ActivityFailure(ActivityIssue.Conflict)
            val id = assignment.item.sourceId
            api.command(id, AssignmentCommandDto(command.wireName, assignment.item.revision, requestId)).toAssignment(id)
        }

        override suspend fun select(signal: SelectionSignal) =
            request {
                with(signal) {
                    val body =
                        SelectionRequestDto(
                            deviceSessionId,
                            sequence,
                            observedAt,
                            "plan",
                            scope.projectId,
                            scope.assistantId,
                            assignment?.id,
                            assignment?.revision,
                            url,
                        )
                    val response = api.select(body)
                    ActivitySelection(deviceSessionId, response.selectionId, scope, response.title, response.expiresAt)
                }
            }

        override suspend fun clear(selection: ActivitySelection) =
            request {
                api.clear(SelectionReceiptDto(selection.deviceSessionId, selection.selectionId)).cleared
            }

        override suspend fun resolve(selection: ActivitySelection) =
            request {
                with(selection) {
                    val receipt = SelectionReceiptDto(deviceSessionId, selectionId, scope.projectId, scope.assistantId)
                    with(api.resolve(receipt)) { SelectedPlan(steps, objective) }
                }
            }

        override suspend fun handoff(id: String) =
            request {
                with(api.handoff(CreateHandoffDto(id))) { ActivityHandoff(code, expiresAt) }
            }

        override suspend fun claim(code: String) = request { api.claim(HandoffCodeDto(code)).toAssignment() }

        override suspend fun revoke(code: String) = request { api.revoke(HandoffCodeDto(code)).revoked }
    }

private class NetworkBriefingRepository(
    private val api: ActivityApi,
) : BriefingRepository {
    override suspend fun advice(
        snapshot: ActivityBriefing,
        source: AdviceSource,
    ): OutcomeAdvice? =
        request(discovery = true) {
            if (!snapshot.contextualAdvice || !snapshot.learning) throw ActivityFailure(ActivityIssue.Unsupported)
            val body = AdviceRequestDto(snapshot.revision, snapshot.scope.projectId, snapshot.scope.assistantId)
            val query =
                when (source) {
                    is AdviceSource.Assignment -> body.copy(assignmentId = source.id)
                    is AdviceSource.Routine -> body.copy(routineId = source.id)
                    is AdviceSource.Draft -> body.copy(steps = source.steps, planId = snapshot.plan?.id)
                }
            val result = api.advice(query)
            if (result.revision != snapshot.revision) throw ActivityFailure(ActivityIssue.Conflict)
            result.advice?.let { item ->
                OutcomeAdvice(item.id, item.title, item.detail, item.examples.map { AdviceExample(it.assignmentId, it.title) }, item.check)
            }
        }

    override suspend fun briefing(scope: InsightScope) =
        request(discovery = true) {
            api.briefing(scope.projectId, scope.assistantId).toBriefing(scope)
        }

    override suspend fun updateBriefing(
        snapshot: ActivityBriefing,
        action: BriefingAction,
    ) = request { api.updateBriefing(snapshot.change(action)).toBriefing(snapshot.scope) }
}

private fun DelegationCapabilitiesDto.toCapabilities() =
    DelegationCapabilities(
        enabled,
        mode,
        context,
        maxSteps,
        frozen,
        policyRevision,
        workflows,
        reminders,
        drafts,
        selectedReminders,
        dailyChangeLimit,
        dailyChangesUsed,
        ownerDailyLimit,
        contextAvailable,
        contextAllowed,
        releases,
        releaseActions,
        resolverAvailable,
        metrics?.let {
            DelegationMetrics(
                it.pendingNotifications,
                it.oldestPendingSeconds,
                it.retries,
                it.duplicateChangesBlocked,
                it.completed,
                it.failed,
                it.uncertain,
            )
        },
    )

private inline fun <T> request(
    discovery: Boolean = false,
    call: () -> T,
): T =
    try {
        call()
    } catch (failure: HttpException) {
        val issue = failure.code().issue(discovery)
        throw ActivityFailure(issue)
    } catch (_: IOException) {
        throw ActivityFailure(ActivityIssue.Offline)
    } catch (_: SerializationException) {
        throw ActivityFailure(ActivityIssue.Unsupported)
    }

private fun Int.issue(discovery: Boolean): ActivityIssue =
    when (this) {
        404 -> if (discovery) ActivityIssue.Unsupported else ActivityIssue.Unavailable
        401, 403, 410 -> ActivityIssue.Unavailable
        409, 412 -> ActivityIssue.Conflict
        429, in 500..599 -> ActivityIssue.Busy
        else -> ActivityIssue.Rejected
    }
