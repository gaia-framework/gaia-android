package com.gaiaframework.gaia.core.model.insights

data class InsightDiagnostics(
    val lastSweepAt: String? = null,
    val pending: Int,
    val staleLease: Boolean,
    val modelRequests: Int,
    val interruptions: Int,
    val sources: List<InsightSourceHealth>,
)

data class InsightSourceHealth(
    val source: String,
    val status: String,
    val checkedAt: String,
    val retryAt: String? = null,
)

data class InsightHistoryPreview(
    val previewId: String,
    val expiresAt: String,
    val items: List<InsightHistoryItem>,
)

data class InsightHistoryItem(
    val id: String,
    val title: String,
    val summary: String,
    val source: String,
    val observedAt: String,
)
