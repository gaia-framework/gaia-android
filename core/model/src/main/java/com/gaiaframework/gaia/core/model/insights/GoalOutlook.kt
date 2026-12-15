package com.gaiaframework.gaia.core.model.insights

enum class OutlookStatus { OnTrack, AtRisk, Behind, Uncertain }

enum class BriefingLength { Brief, Detailed }

val milestoneMinutes = 1..4800

data class GoalOutlook(
    val status: OutlookStatus,
    val summary: String,
    val targetAt: String? = null,
    val startBy: String? = null,
    val milestones: List<PlannedMilestone>,
    val facts: List<String>,
    val risks: List<String>,
    val next: String,
    val evidenceIds: List<String>,
)

data class PlannedMilestone(
    val label: String,
    val minutes: Int,
    val startAt: String? = null,
    val finishAt: String? = null,
)

data class InsightEvaluation(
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
