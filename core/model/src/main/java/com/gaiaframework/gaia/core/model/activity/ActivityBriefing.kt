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
)

data class AssignmentRoutine(
    val id: String,
    val title: String,
    val steps: List<String>,
    val uses: Int,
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
    data object Seen : BriefingAction

    data class Settings(
        val alerts: AssignmentAlerts,
        val learning: Boolean,
    ) : BriefingAction

    data class Objective(
        val title: String,
        val milestones: List<String>,
        val targetAt: String?,
    ) : BriefingAction

    data class UpdateObjective(
        val goalId: String,
        val operation: ObjectiveAction,
    ) : BriefingAction

    data class SaveRoutine(
        val assignment: AssignmentReference,
        val title: String,
    ) : BriefingAction

    data class DeleteRoutine(
        val id: String,
    ) : BriefingAction

    data class Forget(
        val id: String,
    ) : BriefingAction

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
    ) : PlanSource

    data class Replan(
        val assignment: AssignmentReference,
    ) : PlanSource
}
