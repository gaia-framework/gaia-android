package com.gaiaframework.gaia.core.network.dto.insights

import kotlinx.serialization.Serializable

@Serializable
data class InsightDiagnosticsDto(
    val lastSweepAt: String? = null,
    val pending: Int,
    val staleLease: Boolean,
    val modelRequests: Int,
    val interruptions: Int,
    val sources: List<InsightSourceHealthDto>,
)

@Serializable
data class InsightSourceHealthDto(
    val source: String,
    val status: String,
    val checkedAt: String,
    val retryAt: String? = null,
)

@Serializable
data class InsightHistoryPreviewDto(
    val previewId: String,
    val expiresAt: String,
    val items: List<InsightHistoryItemDto>,
)

@Serializable
data class InsightHistoryItemDto(
    val id: String,
    val title: String,
    val summary: String,
    val source: String,
    val observedAt: String,
)

@Serializable
data class InsightHistoryRequestDto(
    val revision: Long,
    val projectId: String? = null,
    val assistantId: String? = null,
    val previewId: String? = null,
    val ids: List<String>? = null,
)

@Serializable
data class InsightHistoryReceiptDto(
    val imported: Int,
)
