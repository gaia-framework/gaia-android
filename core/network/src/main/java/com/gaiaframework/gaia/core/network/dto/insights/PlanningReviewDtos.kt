package com.gaiaframework.gaia.core.network.dto.insights

import kotlinx.serialization.Serializable

@Serializable
data class NextRequestDto(
    val projectId: String? = null,
    val assistantId: String? = null,
    val revision: Long,
    val availableMinutes: Int? = null,
    val availableUntil: String? = null,
    val goalId: String? = null,
)

@Serializable
data class ScenarioRequestDto(
    val projectId: String? = null,
    val assistantId: String? = null,
    val revision: Long,
    val goalId: String,
    val scenario: AssumptionDto,
)

@Serializable
data class AssumptionDto(
    val type: String,
    val startAt: String? = null,
    val endAt: String? = null,
    val targetAt: String? = null,
    val step: Int? = null,
    val minutes: Int? = null,
    val availableAt: String? = null,
    val beforeGoalId: String? = null,
)

@Serializable
data class NextReviewDto(
    val revision: Long,
    val asOf: String,
    val availableMinutes: Int,
    val status: String,
    val recommendation: NextActionDto? = null,
    val limitations: List<String>,
)

@Serializable
data class NextActionDto(
    val goalId: String? = null,
    val itemId: String? = null,
    val title: String,
    val step: String? = null,
    val estimatedMinutes: Int,
    val estimateSource: String,
    val reason: String,
)

@Serializable
data class ComparisonDto(
    val revision: Long,
    val asOf: String,
    val assumption: String,
    val current: GoalOutlookDto? = null,
    val proposed: GoalOutlookDto? = null,
    val affected: List<AffectedGoalDto>,
    val limitations: List<String>,
)

@Serializable
data class AffectedGoalDto(
    val goalId: String,
    val title: String,
    val before: String,
    val after: String,
)
