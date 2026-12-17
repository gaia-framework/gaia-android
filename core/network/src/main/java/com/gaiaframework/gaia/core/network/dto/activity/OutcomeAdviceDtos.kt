package com.gaiaframework.gaia.core.network.dto.activity

import kotlinx.serialization.Serializable

@Serializable
data class AdviceRequestDto(
    val revision: Long,
    val projectId: String? = null,
    val assistantId: String? = null,
    val assignmentId: String? = null,
    val routineId: String? = null,
    val steps: List<String>? = null,
    val planId: String? = null,
) {
    override fun toString() = "AdviceRequestDto(redacted)"
}

@Serializable
data class AdviceReviewDto(
    val revision: Long,
    val advice: OutcomeAdviceDto? = null,
)

@Serializable
data class OutcomeAdviceDto(
    val id: String,
    val title: String,
    val detail: String,
    val examples: List<AdviceExampleDto>,
    val check: String? = null,
)

@Serializable
data class AdviceExampleDto(
    val assignmentId: String,
    val title: String,
)
