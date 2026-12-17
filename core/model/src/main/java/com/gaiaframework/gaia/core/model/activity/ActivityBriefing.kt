package com.gaiaframework.gaia.core.model.activity

import com.gaiaframework.gaia.core.model.insights.InsightScope

enum class AssignmentAlerts { Inbox, Important, All }

data class ActivityBriefing(
    val scope: InsightScope,
    val revision: Long,
    val asOf: String,
    val since: String?,
    val partial: List<String>,
    val total: Int,
    val items: List<BriefingItem>,
    val alerts: AssignmentAlerts,
    val learning: Boolean,
    val goals: List<OngoingObjective>,
    val routines: List<AssignmentRoutine>,
    val lessons: List<OutcomeLesson>,
    val suggestions: List<RoutineSuggestion>,
    val plan: GuidedPlan?,
    val proposalId: String?,
    val planning: PlanningOptions? = null,
    val reliability: OutcomeSummary? = null,
    val linkableGoals: List<InsightGoalRef> = emptyList(),
    val recommendations: List<PlanRecommendation> = emptyList(),
    val contextualAdvice: Boolean = false,
)

data class BriefingItem(
    val item: ActivityItem,
    val reason: String,
)

data class OngoingObjective(
    val id: String,
    val title: String,
    val milestones: List<String>,
    val completed: Int,
    val targetAt: String?,
    val status: String,
    val assignmentIds: List<String>,
    val next: String?,
    val insightGoalId: String? = null,
)

data class AssignmentRoutine(
    val id: String,
    val title: String,
    val steps: List<String>,
    val uses: Int,
    val version: Long? = null,
    val parameters: List<RoutineParameter> = emptyList(),
    val history: List<RoutineVersion> = emptyList(),
    val enabled: Boolean = true,
    val executions: List<RoutineExecution> = emptyList(),
)

data class PlanningOptions(
    val suggestPlans: Boolean,
    val autoReplan: Boolean,
    val suggestRoutines: Boolean,
    val maxReplans: Int,
    val limit: Int,
)

data class OutcomeSummary(
    val verified: Int,
    val confirmed: Int,
    val uncertain: Int,
    val failed: Int,
    val corrected: Int,
    val reversed: Int,
)

data class InsightGoalRef(
    val id: String,
    val title: String,
)

data class PlanRecommendation(
    val assignmentId: String,
    val assignmentRevision: Long,
    val title: String,
    val reason: String,
)

data class RoutineParameter(
    val key: String,
    val label: String,
    val kind: String,
    val value: String? = null,
)

data class RoutineVersion(
    val version: Long,
    val title: String,
    val enabled: Boolean? = null,
    val parameters: List<RoutineParameter>? = null,
)

data class RoutineExecution(
    val assignmentId: String,
    val version: Long,
    val title: String,
    val status: String,
    val updatedAt: String,
)

data class OutcomeLesson(
    val id: String,
    val title: String,
    val detail: String,
    val assignmentId: String,
    val createdAt: String,
)

data class RoutineSuggestion(
    val title: String,
    val detail: String,
    val assignmentId: String,
)

data class GuidedPlan(
    val id: String,
    val title: String,
    val steps: List<String>,
    val explanation: List<String>,
    val preserved: List<String>,
    val removed: List<String>,
    val permission: DelegatedPermission,
    val goalId: String?,
    val sourceId: String?,
    val revision: Long?,
    val changeLimit: Int?,
)

enum class ObjectiveAction(
    val wire: String,
) {
    Pause("pause"),
    Resume("resume"),
    Advance("advance"),
    Finish("finish"),
    Delete("deleteGoal"),
}

sealed interface BriefingAction {
    sealed interface LearningChange : BriefingAction

    data class DismissAdvice(
        val id: String,
    ) : LearningChange

    data object Seen : BriefingAction

    data class Settings(
        val alerts: AssignmentAlerts,
        val learning: Boolean,
    ) : BriefingAction

    data class Objective(
        val title: String,
        val milestones: List<String>,
        val targetAt: String?,
        val insightGoalId: String? = null,
    ) : BriefingAction

    data class UpdateObjective(
        val goalId: String,
        val operation: ObjectiveAction,
    ) : BriefingAction

    sealed interface RoutineChange : BriefingAction

    data class SaveRoutine(
        val assignment: AssignmentReference,
        val title: String,
    ) : RoutineChange

    data class Planning(
        val options: PlanningOptions,
    ) : BriefingAction

    data class EditRoutine(
        val id: String,
        val version: Long,
        val title: String,
        val defaults: Map<String, String>,
        val enabled: Boolean,
    ) : RoutineChange

    data class RestoreRoutine(
        val id: String,
        val version: Long,
        val restoreVersion: Long,
    ) : RoutineChange

    data class DeleteRoutine(
        val id: String,
    ) : RoutineChange

    data class Forget(
        val id: String,
    ) : LearningChange

    sealed interface PlanChange : BriefingAction

    data class Plan(
        val source: PlanSource,
    ) : PlanChange

    data class Propose(
        val planId: String,
        val title: String,
        val steps: List<String>,
    ) : PlanChange

    data class Discard(
        val planId: String,
    ) : PlanChange
}

sealed interface PlanSource {
    data class Text(
        val objective: String,
        val milestones: List<String>,
    ) : PlanSource

    data class Goal(
        val id: String,
    ) : PlanSource

    data class Routine(
        val id: String,
        val inputs: Map<String, String>? = null,
    ) : PlanSource

    data class Replan(
        val assignment: AssignmentReference,
    ) : PlanSource
}
