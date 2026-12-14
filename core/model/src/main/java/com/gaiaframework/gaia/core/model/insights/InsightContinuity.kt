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
)

data class InsightGoal(
    val id: String,
    val title: String,
    val state: String,
    val steps: List<GoalStep>,
    val matches: List<String>,
)

data class GoalStep(
    val label: String,
    val done: Boolean = false,
    val detail: String = "",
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
    data class Settings(
        val rememberFeedback: Boolean? = null,
        val smartCatchUp: Boolean? = null,
        val backgroundInvestigations: Boolean? = null,
        val reviewBehavior: Boolean? = null,
    ) : ContinuityChange

    data class SaveGoal(
        val id: String?,
        val title: String,
        val state: String,
        val steps: List<GoalStep>,
    ) : ContinuityChange {
        val valid get() =
            title.trim().length in 1..100 &&
                state in setOf("active", "paused", "completed") &&
                steps.size in 1..10 &&
                steps.all { it.label.trim().length in 1..180 }
    }

    data class DeleteGoal(
        val id: String,
    ) : ContinuityChange

    data class Reset(
        val id: String? = null,
    ) : ContinuityChange
}
