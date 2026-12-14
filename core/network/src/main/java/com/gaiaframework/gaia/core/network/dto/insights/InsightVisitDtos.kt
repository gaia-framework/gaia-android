package com.gaiaframework.gaia.core.network.dto.insights

import kotlinx.serialization.Serializable

@Serializable
data class InsightCatchUpDto(
    val items: List<InsightDto>,
    val lastVisitAt: String? = null,
    val asOf: String,
    val checkpoint: String? = null,
    val remaining: Int,
)

@Serializable
data class InsightReviewRequestDto(
    val checkpoint: String,
    val projectId: String? = null,
    val assistantId: String? = null,
)

@Serializable
data class InsightReviewReceiptDto(
    val reviewed: Int,
)

@Serializable
data class QuietReasonDto(
    val code: String,
    val label: String,
    val count: Int,
)

@Serializable
data class QuietDecisionDto(
    val eligible: Int,
    val reasons: List<QuietReasonDto>,
)

@Serializable
data class InsightQuietReportDto(
    val asOf: String,
    val eligible: Int,
    val reasons: List<QuietReasonDto>,
    val preview: QuietDecisionDto? = null,
)

@Serializable
data class InsightQuietOptionsDto(
    val quietStart: String? = null,
    val quietEnd: String? = null,
    val dailyLimit: Int? = null,
    val level: String? = null,
    val toast: Boolean? = null,
    val push: Boolean? = null,
    val voice: Boolean? = null,
)

@Serializable
data class InsightQuietRequestDto(
    val projectId: String? = null,
    val assistantId: String? = null,
    val preview: InsightQuietOptionsDto? = null,
)
