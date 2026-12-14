package com.gaiaframework.gaia.core.model.insights

data class InsightCatchUp(
    val items: List<Insight>,
    val lastVisitAt: String?,
    val asOf: String,
    val checkpoint: String?,
    val remaining: Int,
)

data class QuietReason(
    val code: String,
    val label: String,
    val count: Int,
)

data class QuietDecision(
    val eligible: Int,
    val reasons: List<QuietReason>,
)

data class InsightQuietReport(
    val asOf: String,
    val current: QuietDecision,
    val preview: QuietDecision?,
)

/** These overrides are used only for the server's read-only simulation. */
data class InsightQuietOptions(
    val quietStart: String? = null,
    val quietEnd: String? = null,
    val dailyLimit: Int? = null,
    val level: String? = null,
    val toast: Boolean? = null,
    val push: Boolean? = null,
    val voice: Boolean? = null,
)
