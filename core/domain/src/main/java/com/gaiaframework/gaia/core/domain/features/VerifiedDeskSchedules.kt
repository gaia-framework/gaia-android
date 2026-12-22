package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.approvalPreviewErrors
import com.gaiaframework.gaia.core.model.desk.DeskBriefing
import com.gaiaframework.gaia.core.model.desk.DeskBriefingSchedule
import com.gaiaframework.gaia.core.model.desk.DeskFollowUp
import com.gaiaframework.gaia.core.model.desk.DeskTrackingApproval
import com.gaiaframework.gaia.core.model.desk.mailDeadline
import com.gaiaframework.gaia.core.model.desk.scheduleCancellations
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones

/** A stop request contains only an ID. Bind the owner's matching schedule to the entire reviewed approval and sign-in. */
class VerifiedDeskSchedules private constructor(
    private val approval: PendingRunApproval,
    private val current: () -> Boolean,
    val briefings: Map<String, DeskBriefingSchedule>,
    val followUps: Map<String, DeskFollowUp>,
) {
    fun matches(request: PendingRunApproval) = request == approval && current()

    companion object {
        suspend fun load(
            approval: PendingRunApproval,
            desk: DeskRepository,
            current: () -> Boolean,
        ): VerifiedDeskSchedules? {
            val targets = approval.scheduleCancellations
            if (targets.isEmpty() || approval.approvalPreviewErrors.isNotEmpty() || !current()) return null
            val (briefings, replies) = targets.partition { it.briefing }
            val schedules = if (briefings.isEmpty()) emptyList() else desk.briefings()
            if (!current()) return null
            val threads = if (replies.isEmpty()) emptyList() else desk.followUps()
            return matchSchedules(approval, current, schedules, threads)
        }

        private fun matchSchedules(
            approval: PendingRunApproval,
            current: () -> Boolean,
            schedules: List<DeskBriefing>,
            threads: List<DeskFollowUp>,
        ): VerifiedDeskSchedules? {
            if (!current()) return null
            val (briefings, replies) = approval.scheduleCancellations.partition { it.briefing }
            val matchedSchedules = briefings.associate { it.id to (schedules.match(it) ?: return null) }
            val matchedThreads =
                replies.associate { target ->
                    val thread = threads.singleOrNull { it.id == target.id }?.takeIf { it.reviewable() } ?: return null
                    target.id to thread
                }
            return VerifiedDeskSchedules(approval, current, matchedSchedules, matchedThreads)
        }
    }
}

private fun List<DeskBriefing>.match(target: DeskTrackingApproval.Cancel): DeskBriefingSchedule? {
    val schedule = singleOrNull { it.id == target.id }?.schedule ?: return null
    return schedule.takeIf { InsightTimeZones.resolve(it.timeZone) != null }
}

private fun DeskFollowUp.reviewable(): Boolean {
    if (provider !in setOf("google", "microsoft") || providerAccountId.isBlank()) return false
    if (expectedEmail.isBlank() || messageId.isBlank()) return false
    return InsightTimeZones.resolve(timeZone) != null && mailDeadline(dueAt) != null
}

fun PendingRunApproval.hasVerifiedSchedules(schedules: VerifiedDeskSchedules?) = schedules?.matches(this) ?: scheduleCancellations.isEmpty()
