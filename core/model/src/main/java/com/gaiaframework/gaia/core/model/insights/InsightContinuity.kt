package com.gaiaframework.gaia.core.model.insights

data class InsightContinuity(
    val revision: Long,
    val rememberFeedback: Boolean,
    val smartCatchUp: Boolean,
    val backgroundInvestigations: Boolean,
    val reviewBehavior: Boolean,
    val goals: List<InsightGoal>,
    val signals: List<FeedbackSignal>,
    val groups: List<InsightGroup>,
    val reflections: List<String>,
    val suggestions: List<InsightSuggestion> = emptyList(),
    val situations: List<InsightSituation>? = null,
    val investigationLimit: Int? = null,
    val spokenBriefings: Boolean? = null,
    val briefingLength: BriefingLength? = null,
    val evaluation: InsightEvaluation? = null,
    val workSchedule: List<WorkHours>? = null,
    val timeZone: String? = null,
    val contextualPlanning: Boolean = false,
) {
    val supportsGoalPlanning get() = workSchedule != null || spokenBriefings != null
}

data class InsightSuggestion(
    val id: String,
    val text: String,
    val undo: Boolean = false,
    val effect: String? = null,
    val question: Boolean = false,
    val evidence: String? = null,
)

data class InsightGoal(
    val id: String,
    val title: String,
    val state: String,
    val steps: List<GoalStep>,
    val matches: List<String>,
    val targetAt: String? = null,
)

data class GoalStep(
    val label: String,
    val done: Boolean = false,
    val detail: String = "",
    val minutes: Int? = null,
) {
    val automatic get() = detail.isNotBlank() || label.trim().substringBefore(' ', missingDelimiterValue = "") in reserved
}

private val reserved = setOf("pr", "release", "npm", "consumer")

data class FeedbackSignal(
    val id: String,
    val kind: String,
    val reason: String,
    val expiresAt: String,
)

data class InsightGroup(
    val title: String,
    val summary: String,
    val itemIds: List<String>,
    val urgent: Boolean,
)

sealed interface ContinuityChange {
    data class Suggestion(
        val id: String,
        val accept: Boolean,
    ) : ContinuityChange

    data class Settings(
        val rememberFeedback: Boolean? = null,
        val smartCatchUp: Boolean? = null,
        val backgroundInvestigations: Boolean? = null,
        val reviewBehavior: Boolean? = null,
        val investigationLimit: Int? = null,
        val spokenBriefings: Boolean? = null,
        val briefingLength: BriefingLength? = null,
        val workSchedule: List<WorkHours>? = null,
        val timeZone: String? = null,
    ) : ContinuityChange

    data class Link(
        val id: String,
        val itemId: String,
        val decision: LinkDecision,
        val itemRevision: Long? = null,
        val relation: GoalRelation? = null,
    ) : ContinuityChange

    data class SaveGoal(
        val id: String?,
        val title: String,
        val state: String,
        val steps: List<GoalStep>,
        val targetAt: String? = null,
        val includePlanning: Boolean = false,
    ) : ContinuityChange {
        val hasDuplicateSteps get() = steps.distinctBy { it.label.trim() }.size != steps.size

        val valid get() =
            title.trim().length in 1..100 &&
                state in setOf("active", "paused", "completed") &&
                steps.size in 1..10 &&
                !hasDuplicateSteps &&
                steps.all { it.label.trim().length in 1..180 && (it.minutes == null || it.minutes in milestoneMinutes) }
    }

    data class DeleteGoal(
        val id: String,
    ) : ContinuityChange

    data class Reset(
        val id: String? = null,
    ) : ContinuityChange
}
