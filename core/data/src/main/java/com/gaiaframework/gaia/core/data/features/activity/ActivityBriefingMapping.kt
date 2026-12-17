package com.gaiaframework.gaia.core.data.features.activity

import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityIssue
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.ActivityItem
import com.gaiaframework.gaia.core.model.activity.AssignmentAlerts
import com.gaiaframework.gaia.core.model.activity.AssignmentRoutine
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.BriefingItem
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.model.activity.GuidedPlan
import com.gaiaframework.gaia.core.model.activity.InsightGoalRef
import com.gaiaframework.gaia.core.model.activity.OngoingObjective
import com.gaiaframework.gaia.core.model.activity.OutcomeLesson
import com.gaiaframework.gaia.core.model.activity.OutcomeSummary
import com.gaiaframework.gaia.core.model.activity.PlanRecommendation
import com.gaiaframework.gaia.core.model.activity.PlanSource
import com.gaiaframework.gaia.core.model.activity.PlanningOptions
import com.gaiaframework.gaia.core.model.activity.RoutineExecution
import com.gaiaframework.gaia.core.model.activity.RoutineParameter
import com.gaiaframework.gaia.core.model.activity.RoutineSuggestion
import com.gaiaframework.gaia.core.model.activity.RoutineVersion
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.network.dto.activity.ActivityBriefingDto
import com.gaiaframework.gaia.core.network.dto.activity.BriefingChangeDto
import com.gaiaframework.gaia.core.network.dto.activity.BriefingItemDto
import com.gaiaframework.gaia.core.network.dto.activity.GuidedPlanDto
import com.gaiaframework.gaia.core.network.dto.activity.RoutineDto
import com.gaiaframework.gaia.core.network.dto.activity.RoutineParameterDto

internal fun ActivityBriefingDto.toBriefing(scope: InsightScope): ActivityBriefing {
    if (revision < 0) throw ActivityFailure(ActivityIssue.Unsupported)
    return ActivityBriefing(
        scope,
        revision,
        asOf,
        since,
        partial,
        total,
        items.take(3).map { it.toItem(scope) },
        AssignmentAlerts.entries.singleOrNull { it.name.lowercase() == alerts } ?: throw ActivityFailure(ActivityIssue.Unsupported),
        learning,
        goals.map {
            OngoingObjective(
                it.id,
                it.title,
                it.milestones,
                it.completed,
                it.targetAt,
                it.status,
                it.assignmentIds,
                it.next,
                it.insightGoalId,
            )
        },
        routines.map { it.toRoutine() },
        lessons.map { OutcomeLesson(it.id, it.title, it.detail, it.assignmentId, it.createdAt) },
        suggestions.map { RoutineSuggestion(it.title, it.detail, it.assignmentId) },
        plan?.toPlan(),
        proposalId,
        planning?.let { PlanningOptions(it.suggestPlans, it.autoReplan, it.suggestRoutines, it.maxReplans, it.limit) },
        reliability?.let { OutcomeSummary(it.verified, it.confirmed, it.uncertain, it.failed, it.corrected, it.reversed) },
        linkableGoals.map { InsightGoalRef(it.id, it.title) },
        recommendations.map { PlanRecommendation(it.assignmentId, it.assignmentRevision, it.title, it.reason) },
        contextualAdvice == true && learning,
    )
}

private fun RoutineParameterDto.toParameter() = RoutineParameter(key, label, kind, value)

private fun RoutineDto.toRoutine() =
    AssignmentRoutine(
        id,
        title,
        steps,
        uses,
        version,
        parameters.map { it.toParameter() },
        history.map { entry ->
            RoutineVersion(entry.version, entry.title, entry.enabled, entry.parameters?.map { it.toParameter() })
        },
        enabled,
        executions.map { RoutineExecution(it.assignmentId, it.version, it.title, it.status, it.updatedAt) },
    )

private fun BriefingItemDto.toItem(scope: InsightScope): BriefingItem {
    // A briefing link is a read-only hint. Fetch the full assignment to get its actionable revision.
    val item =
        ActivityItem(
            id,
            source,
            sourceId,
            title,
            status,
            detail,
            updatedAt,
            0,
            needsYou,
            conversationId,
            scope.projectId,
            scope.assistantId,
        )
    return BriefingItem(item, reason)
}

private fun GuidedPlanDto.toPlan(): GuidedPlan {
    val allowed = listOf(DelegatedPermission.Track, DelegatedPermission.Prepare, DelegatedPermission.Review)
    val level = allowed.singleOrNull { it.name.lowercase() == permission } ?: throw ActivityFailure(ActivityIssue.Unsupported)
    return GuidedPlan(id, title, steps, explanation, preserved, removed, level, goalId, sourceId, revision, changeLimit)
}

internal fun ActivityBriefing.change(action: BriefingAction): BriefingChangeDto =
    when (action) {
        BriefingAction.Seen -> seen()
        is BriefingAction.Settings -> change("settings").copy(alerts = action.alerts.name.lowercase(), learning = action.learning)
        is BriefingAction.Objective ->
            change("objective").copy(
                title = action.title,
                milestones = action.milestones,
                targetAt = action.targetAt,
                insightGoalId = action.insightGoalId,
            )
        is BriefingAction.UpdateObjective -> change(action.operation.wire).copy(goalId = action.goalId)
        is BriefingAction.RoutineChange -> changeRoutine(action)
        is BriefingAction.Planning ->
            change("planning").copy(
                suggestPlans = action.options.suggestPlans,
                autoReplan = action.options.autoReplan,
                suggestRoutines = action.options.suggestRoutines,
                maxReplans = action.options.maxReplans,
            )
        is BriefingAction.LearningChange -> changeLearning(action)
        is BriefingAction.PlanChange -> changePlan(action)
    }

private fun ActivityBriefing.changeLearning(action: BriefingAction.LearningChange) =
    when (action) {
        is BriefingAction.Forget -> change("forget").copy(lessonId = action.id)
        is BriefingAction.DismissAdvice -> change("dismissAdvice").copy(adviceId = action.id)
    }

private fun ActivityBriefing.changeRoutine(action: BriefingAction.RoutineChange) =
    when (action) {
        is BriefingAction.SaveRoutine ->
            change("routine").copy(
                title = action.title,
                assignmentId = action.assignment.id,
                assignmentRevision = action.assignment.revision,
            )
        is BriefingAction.EditRoutine ->
            change("editRoutine").copy(
                routineId = action.id,
                version = action.version,
                title = action.title,
                defaults = action.defaults,
                enabled = action.enabled,
            )
        is BriefingAction.RestoreRoutine ->
            change("restoreRoutine").copy(routineId = action.id, version = action.version, restoreVersion = action.restoreVersion)
        is BriefingAction.DeleteRoutine -> change("deleteRoutine").copy(routineId = action.id)
    }

private fun ActivityBriefing.changePlan(action: BriefingAction.PlanChange) =
    when (action) {
        is BriefingAction.Plan -> change("plan").from(action.source)
        is BriefingAction.Propose -> change("propose").copy(planId = action.planId, title = action.title, steps = action.steps)
        is BriefingAction.Discard -> change("discard").copy(planId = action.planId)
    }

private fun ActivityBriefing.seen(): BriefingChangeDto {
    if (partial.isNotEmpty()) throw ActivityFailure(ActivityIssue.Rejected)
    return change("seen").copy(asOf = asOf)
}

private fun ActivityBriefing.change(name: String) = BriefingChangeDto(name, revision, scope.projectId, scope.assistantId)

private fun BriefingChangeDto.from(source: PlanSource) =
    when (source) {
        is PlanSource.Text -> copy(objective = source.objective, milestones = source.milestones.ifEmpty { null })
        is PlanSource.Goal -> copy(goalId = source.id)
        is PlanSource.Routine -> copy(routineId = source.id, inputs = source.inputs)
        is PlanSource.Replan -> copy(assignmentId = source.assignment.id, assignmentRevision = source.assignment.revision)
    }
