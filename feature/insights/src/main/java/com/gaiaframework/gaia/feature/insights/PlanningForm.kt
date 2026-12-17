package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.model.insights.Assumption
import com.gaiaframework.gaia.core.model.insights.InsightGoal
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones
import com.gaiaframework.gaia.core.model.insights.PlanningQuery
import com.gaiaframework.gaia.core.model.insights.PlanningReview
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal val InsightGoal.availableForPlanning: Boolean
    get() = state == "active" && steps.any { !it.done }

private fun List<InsightGoal>.allowsSelection(id: String?) = id == null || any { it.id == id }

internal fun InsightGoal.availableChanges(other: List<InsightGoal>) =
    ScenarioChoice.entries.filter { choice ->
        when (choice) {
            ScenarioChoice.Prioritize -> other.isNotEmpty()
            ScenarioChoice.Effort -> steps.any { !it.done }
            ScenarioChoice.Dependency -> steps.any { it.automatic && !it.done } && steps.any { !it.automatic && !it.done }
            else -> true
        }
    }

enum class ScenarioChoice(
    val label: String,
) {
    Delay("Start later"),
    Target("Change target"),
    Busy("Block time"),
    Effort("Change effort"),
    Dependency("Wait for a dependency"),
    Prioritize("Move ahead of another goal"),
}

enum class WindowChoice(
    val label: String,
) {
    Preset("Preset"),
    Minutes("Custom"),
    Until("Until a time"),
    Automatic("Use my schedule"),
}

data class PlanningForm(
    val scope: InsightScope,
    val revision: Long,
    val zoneName: String,
    val goalId: String?,
    val start: LocalDateTime,
    val end: LocalDateTime = start.plusHours(1),
    val minutes: String = "30",
    val window: WindowChoice = WindowChoice.Minutes,
    val scenario: ScenarioChoice = ScenarioChoice.Delay,
    val step: Int? = null,
    val before: String? = null,
    val focusGoalId: String? = null,
) {
    val zone: ZoneId get() = InsightTimeZones.resolve(zoneName) ?: ZoneId.of("UTC")
    val duration: Int? get() = minutes.toIntOrNull()?.takeIf { it in 1..1440 }

    fun validFor(state: InsightsUiState): Boolean {
        val snapshot = state.continuity ?: return false
        return state.scope == scope &&
            snapshot.revision == revision &&
            state.zoneName == zoneName &&
            snapshot.contextualPlanning &&
            supportsSelection(snapshot.goals.filter { it.availableForPlanning }) &&
            state.collecting
    }

    // Automatic progress can change without changing the owner's settings revision.
    private fun supportsSelection(goals: List<InsightGoal>): Boolean {
        if (goalId == null) return goals.allowsSelection(focusGoalId)
        val goal = goals.find { it.id == goalId } ?: return false
        val other = goals.filter { it.id != goalId }
        if (scenario !in goal.availableChanges(other)) return false
        return when (scenario) {
            ScenarioChoice.Effort -> step == null || goal.steps.getOrNull(step - 1)?.done == false
            ScenarioChoice.Prioritize -> other.allowsSelection(before)
            else -> true
        }
    }

    fun horizon(now: Instant): Instant = now.plus(if (goalId == null) 1 else 42, ChronoUnit.DAYS)

    fun query(now: Instant): PlanningQuery? {
        val limit = horizon(now)
        val from = start.toTarget(zone, null)?.instant()?.takeIf { it > now && it <= limit }
        if (goalId == null) {
            return when (window) {
                WindowChoice.Minutes, WindowChoice.Preset -> duration?.let { PlanningQuery.Available(it, goalId = focusGoalId) }
                WindowChoice.Until -> from?.let { PlanningQuery.Available(until = it, goalId = focusGoalId) }
                WindowChoice.Automatic -> PlanningQuery.Available(goalId = focusGoalId)
            }
        }
        return assumption(from, limit)?.let { PlanningQuery.Compare(goalId, it) }
    }

    private fun busyTime(
        from: Instant?,
        limit: Instant,
    ): Assumption.Busy? {
        val startAt = from ?: return null
        val until = end.toTarget(zone, null)?.instant()?.takeIf { it > startAt && it <= limit } ?: return null
        return Assumption.Busy(startAt, until)
    }

    private fun assumption(
        from: Instant?,
        limit: Instant,
    ): Assumption? =
        when (scenario) {
            ScenarioChoice.Delay -> from?.let(Assumption::Delay)
            ScenarioChoice.Target -> from?.let(Assumption::Target)
            ScenarioChoice.Busy -> busyTime(from, limit)
            ScenarioChoice.Effort -> step?.takeIf { it > 0 }?.let { index -> duration?.let { Assumption.Effort(index, it) } }
            ScenarioChoice.Dependency -> from?.let(Assumption::Dependency)
            ScenarioChoice.Prioritize -> before?.takeIf { it != goalId }?.let(Assumption::Prioritize)
        }
}

internal fun InsightsUiState.beginPlan(goalId: String?): PlanningForm {
    val zone = InsightTimeZones.resolve(zoneName) ?: ZoneId.of("UTC")
    val start =
        LocalDateTime
            .now(zone)
            .plusHours(1)
            .withSecond(0)
            .withNano(0)
    return PlanningForm(scope, requireNotNull(continuity).revision, zoneName, goalId, start, window = WindowChoice.Preset)
}

internal fun InsightsUiState.whilePlanning(action: InsightsAction): InsightsUiState =
    if (action is InsightsAction.Plan && action.form == null) editPlanning(null) else this

internal fun InsightsUiState.editPlanning(form: PlanningForm?): InsightsUiState {
    if (busy && form != null) return this
    return copy(planningForm = form?.takeIf { it.validFor(this) }, planningError = null, planningReview = null)
}

internal fun InsightsUiState.planningQuery(form: PlanningForm): PlanningQuery? {
    if (planningForm != form || reviewPage != InsightReviewPage.Goals || !form.validFor(this)) return null
    return form.query(Instant.now())
}

internal data class PlanningAnswer(
    val review: PlanningReview? = null,
    val error: String? = null,
)

internal suspend fun InsightRepository.reviewPlan(
    form: PlanningForm,
    query: PlanningQuery,
): PlanningAnswer =
    try {
        PlanningAnswer(review = evaluate(form.scope, form.revision, query))
    } catch (failure: InsightFailure) {
        if (failure.issue != InsightIssue.Rejected) throw failure
        PlanningAnswer(error = "This option isn't available. Check the inputs or try another change.")
    }

internal fun InsightsUiState.withAnswer(
    form: PlanningForm,
    answer: PlanningAnswer,
): InsightsUiState =
    if (planningForm == form && form.validFor(this)) {
        copy(planningReview = answer.review, planningError = answer.error)
    } else {
        this
    }
