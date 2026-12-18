package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.ActivityCounts
import com.gaiaframework.gaia.core.model.activity.ActivityHandoff
import com.gaiaframework.gaia.core.model.activity.ActivityPage
import com.gaiaframework.gaia.core.model.activity.ActivitySection
import com.gaiaframework.gaia.core.model.activity.ActivitySelection
import com.gaiaframework.gaia.core.model.activity.AdviceSource
import com.gaiaframework.gaia.core.model.activity.AppointmentChoices
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.AssignmentCommand
import com.gaiaframework.gaia.core.model.activity.AssignmentDraft
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.DelegationCapabilities
import com.gaiaframework.gaia.core.model.activity.OutcomeAdvice
import com.gaiaframework.gaia.core.model.activity.SelectedPlan
import com.gaiaframework.gaia.core.model.activity.SelectionSignal
import com.gaiaframework.gaia.core.model.insights.InsightScope

interface BriefingRepository {
    suspend fun advice(
        snapshot: ActivityBriefing,
        source: AdviceSource,
    ): OutcomeAdvice?

    suspend fun briefing(scope: InsightScope): ActivityBriefing

    suspend fun updateBriefing(
        snapshot: ActivityBriefing,
        action: BriefingAction,
    ): ActivityBriefing
}

interface ActivityRepository : BriefingRepository {
    suspend fun capabilities(): DelegationCapabilities

    suspend fun policy(
        frozen: Boolean,
        revision: Long,
    ): DelegationCapabilities

    suspend fun limits(
        policy: DelegationCapabilities,
        ownerDailyLimit: Int?,
        contextAllowed: Boolean?,
    ): DelegationCapabilities

    suspend fun appointments(): AppointmentChoices

    suspend fun summary(): ActivityCounts

    suspend fun list(
        section: ActivitySection,
        cursor: String? = null,
    ): ActivityPage

    suspend fun assignment(id: String): Assignment

    suspend fun propose(draft: AssignmentDraft): Assignment

    suspend fun start(
        proposal: Assignment,
        requestId: String,
    ): Assignment

    suspend fun command(
        assignment: Assignment,
        command: AssignmentCommand,
        requestId: String,
    ): Assignment

    suspend fun handoff(id: String): ActivityHandoff

    suspend fun claim(code: String): Assignment

    suspend fun revoke(code: String): Boolean

    suspend fun select(signal: SelectionSignal): ActivitySelection

    suspend fun resolve(selection: ActivitySelection): SelectedPlan

    suspend fun clear(selection: ActivitySelection): Boolean
}

enum class ActivityIssue { Unsupported, Conflict, Unavailable, Offline, Rejected, Busy }

class ActivityFailure(
    val issue: ActivityIssue,
) : RuntimeException()
