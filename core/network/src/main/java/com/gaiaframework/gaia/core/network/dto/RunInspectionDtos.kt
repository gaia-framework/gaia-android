package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class RunInspectionDto(
    val runId: String,
    val status: String,
    val createdAt: String,
    val completedAt: String? = null,
    val statusDetail: String? = null,
    val origin: String? = null,
    val model: String? = null,
    val admissionTraceId: String? = null,
    val context: RunContextDto,
    val usage: RunUsageDto,
    val timeline: List<InspectionEventDto>,
    val gaps: List<String>,
    val diagnostics: RunDiagnosticsDto? = null,
    val tree: InspectionTreeDto? = null,
    val feedbackEnabled: Boolean = false,
    val feedback: RunFeedbackDto? = null,
    val versions: RunVersionsDto? = null,
    val team: TeamInspectionDto? = null,
)

@Serializable
data class RunContextDto(
    val historyMessages: Long? = null,
    val availableTools: Long? = null,
    val scope: String? = null,
    val memoryClaims: Long? = null,
    val compactions: Long? = null,
    val contextCountingSkips: Long? = null,
)

@Serializable
data class RunUsageDto(
    val inputTokens: Long? = null,
    val outputTokens: Long? = null,
    val cachedInputTokens: Long? = null,
    val reasoningOutputTokens: Long? = null,
    val reportedCostMicroUnits: Long? = null,
    val estimatedCostMicroUnits: Long? = null,
    val reservations: Long? = null,
    val missingTokenReports: Long? = null,
    val unpriced: Long? = null,
)

@Serializable
data class InspectionEventDto(
    val kind: String,
    val at: String,
    val state: String? = null,
    val status: String? = null,
    val usage: RunUsageDto? = null,
    val name: String? = null,
    val decidedAt: String? = null,
    val completedAt: String? = null,
    val reservedCostMicroUnits: Long? = null,
    val runId: String? = null,
)

@Serializable
data class RunDiagnosticsDto(
    val operations: List<RunOperationDto> = emptyList(),
    val truncated: Boolean = false,
    val context: Map<String, Long>? = null,
    val warnings: List<String> = emptyList(),
)

@Serializable
data class RunOperationDto(
    val kind: String,
    val at: String,
    val status: String,
    val durationMs: Double? = null,
    val name: String? = null,
    val provider: String? = null,
    val model: String? = null,
    val reason: String? = null,
    val httpStatus: Int? = null,
    val waitMs: Long? = null,
    val retries: Long? = null,
    val inputTokens: Long? = null,
    val outputTokens: Long? = null,
)

@Serializable
data class InspectionTreeDto(
    val nodes: List<InspectionNodeDto>,
    val usage: RunUsageDto,
    val partial: Boolean,
)

@Serializable
data class InspectionNodeDto(
    val runId: String,
    val status: String,
    val createdAt: String,
    val usage: RunUsageDto,
    val completedAt: String? = null,
    val parentRunId: String? = null,
    val model: String? = null,
)

@Serializable
data class RunFeedbackDto(
    val rating: String,
    val reason: String? = null,
)

@Serializable
data class ExperienceSampleDto(
    val stage: String,
    val durationMs: Long,
)

@Serializable
data class InspectionConfigurationDto(
    val sampleRate: Double = 0.0,
    val inspectionEnabled: Boolean = false,
    val conversationInspectionEnabled: Boolean = false,
    val coverageEnabled: Boolean = false,
)

@Serializable
data class ExperienceCoverageDto(
    val stage: String,
    val outcome: String,
    val count: Int,
)

@Serializable
data class ExperienceBatchDto(
    val platform: String,
    val samples: List<ExperienceSampleDto>,
    val coverage: List<ExperienceCoverageDto>? = null,
)

@Serializable
data class FeedbackReceiptDto(
    val ok: Boolean,
)
