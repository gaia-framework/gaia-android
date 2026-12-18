package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.model.insights.AffectedGoal
import com.gaiaframework.gaia.core.model.insights.Assumption
import com.gaiaframework.gaia.core.model.insights.EstimateSource
import com.gaiaframework.gaia.core.model.insights.FitStatus
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.NextAction
import com.gaiaframework.gaia.core.model.insights.PlanningQuery
import com.gaiaframework.gaia.core.model.insights.PlanningReview
import com.gaiaframework.gaia.core.network.InsightApi
import com.gaiaframework.gaia.core.network.dto.insights.AssumptionDto
import com.gaiaframework.gaia.core.network.dto.insights.ComparisonDto
import com.gaiaframework.gaia.core.network.dto.insights.NextRequestDto
import com.gaiaframework.gaia.core.network.dto.insights.NextReviewDto
import com.gaiaframework.gaia.core.network.dto.insights.ScenarioRequestDto

internal suspend fun InsightApi.evaluate(
    scope: InsightScope,
    revision: Long,
    query: PlanningQuery,
): PlanningReview {
    val result =
        when (query) {
            is PlanningQuery.Available ->
                next(
                    NextRequestDto(
                        scope.projectId,
                        scope.assistantId,
                        revision,
                        query.minutes,
                        query.until?.toString(),
                        query.goalId,
                    ),
                ).review()
            is PlanningQuery.Compare ->
                scenario(
                    ScenarioRequestDto(
                        scope.projectId,
                        scope.assistantId,
                        revision,
                        query.goalId,
                        query.assumption.dto(),
                    ),
                ).review()
        }
    if (result.revision != revision) throw InsightFailure(InsightIssue.Conflict)
    return result
}

internal fun Assumption.dto(): AssumptionDto =
    when (this) {
        is Assumption.Delay -> AssumptionDto("delay_start", startAt = start.toString())
        is Assumption.Target -> AssumptionDto("target", targetAt = target.toString())
        is Assumption.Busy -> AssumptionDto("busy", startAt = start.toString(), endAt = end.toString())
        is Assumption.Effort -> AssumptionDto("effort", step = step, minutes = minutes)
        is Assumption.Dependency -> AssumptionDto("dependency", availableAt = available.toString())
        is Assumption.Prioritize -> AssumptionDto("prioritize", beforeGoalId = beforeGoalId)
    }

private fun NextReviewDto.review(): PlanningReview.Next {
    val fit =
        when (status) {
            "recommended" -> FitStatus.Recommended
            "no_fit" -> FitStatus.NoFit
            else -> FitStatus.Uncertain
        }
    val action =
        recommendation?.takeIf { fit == FitStatus.Recommended && it.estimatedMinutes in 1..availableMinutes }?.let {
            val source =
                EstimateSource.entries.find { name -> name.name.lowercase() == it.estimateSource }
                    ?: throw InsightFailure(InsightIssue.Unsupported)
            NextAction(it.goalId, it.itemId, it.title, it.step, it.estimatedMinutes, source, it.reason)
        }
    if (fit == FitStatus.Recommended && action == null) throw InsightFailure(InsightIssue.Unsupported)
    return PlanningReview.Next(revision, asOf, limitations, availableMinutes, fit, action)
}

private fun ComparisonDto.review() =
    PlanningReview.Comparison(
        revision,
        asOf,
        limitations,
        assumption,
        current?.toOutlook(emptyList()),
        proposed?.toOutlook(emptyList()),
        affected.map { AffectedGoal(it.goalId, it.title, it.before, it.after) },
    )
