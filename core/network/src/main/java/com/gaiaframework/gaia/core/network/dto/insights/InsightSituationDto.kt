package com.gaiaframework.gaia.core.network.dto.insights

import kotlinx.serialization.Serializable

@Serializable
data class InsightSituationDto(
    val id: String,
    val title: String,
    val summary: String,
    val updatedAt: String,
    val links: List<SituationLinkDto>,
    val history: List<SituationEventDto>,
    val plan: String? = null,
    val investigation: String? = null,
    val outlook: GoalOutlookDto? = null,
)

@Serializable
data class SituationLinkDto(
    val itemId: String,
    val title: String,
    val reason: String,
    val relationship: String,
)

@Serializable
data class SituationEventDto(
    val at: String,
    val detail: String,
)
