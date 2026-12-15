package com.gaiaframework.gaia.core.network.dto.insights

import kotlinx.serialization.Serializable

@Serializable
data class GoalOutlookDto(
    val status: String,
    val summary: String,
    val targetAt: String? = null,
    val startBy: String? = null,
    val milestones: List<PlannedMilestoneDto>,
    val facts: List<String>,
    val risks: List<String>,
    val next: String,
    val evidenceIds: List<String>,
)

@Serializable
data class PlannedMilestoneDto(
    val label: String,
    val minutes: Int,
    val startAt: String? = null,
    val finishAt: String? = null,
)

@Serializable
data class InsightEvaluationDto(
    val days: Int,
    val helpful: Int,
    val inaccurate: Int,
    val mistimed: Int,
    val missed: Int,
    val dismissed: Int,
    val previousHelpful: Int,
    val previousRated: Int,
    val rated: Int,
    val summary: String,
    val advice: String,
)
