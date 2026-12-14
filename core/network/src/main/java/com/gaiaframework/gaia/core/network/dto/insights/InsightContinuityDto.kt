package com.gaiaframework.gaia.core.network.dto.insights

import kotlinx.serialization.Serializable

@Serializable
data class InsightContinuityDto(
    val revision: Long,
    val rememberFeedback: Boolean,
    val smartCatchUp: Boolean,
    val backgroundInvestigations: Boolean,
    val reviewBehavior: Boolean,
    val goals: List<InsightGoalDto>,
    val signals: List<FeedbackSignalDto>,
    val groups: List<InsightGroupDto>,
    val reflections: List<String>,
)

@Serializable
data class InsightGoalDto(
    val id: String,
    val title: String,
    val state: String,
    val steps: List<GoalStepDto>,
    val matches: List<String>,
)

@Serializable
data class GoalStepDto(
    val label: String,
    val done: Boolean,
    val detail: String = "",
)

@Serializable
data class FeedbackSignalDto(
    val id: String,
    val kind: String,
    val reason: String,
    val expiresAt: String,
)

@Serializable
data class InsightGroupDto(
    val title: String,
    val summary: String,
    val itemIds: List<String>,
    val urgent: Boolean,
)
