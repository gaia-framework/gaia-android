package com.gaiaframework.gaia.core.model

data class RunInspection(
    val runId: String,
    val status: String,
    val createdAt: String,
    val completedAt: String? = null,
    val statusDetail: String? = null,
    val origin: String? = null,
    val model: String? = null,
    val admissionTraceId: String? = null,
    val context: RunContext,
    val usage: RunUsage,
    val timeline: List<InspectionEvent>,
    val gaps: List<String>,
    val diagnostics: RunDiagnostics? = null,
    val tree: InspectionTree? = null,
    val feedbackEnabled: Boolean = false,
    val feedback: RunFeedback? = null,
    val versions: RunVersions? = null,
    val team: TeamInspection? = null,
)

data class RunContext(
    val historyMessages: Long? = null,
    val availableTools: Long? = null,
    val scope: String? = null,
    val memoryClaims: Long? = null,
    val compactions: Long? = null,
    val contextCountingSkips: Long? = null,
)

data class RunUsage(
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

data class InspectionEvent(
    val kind: String,
    val at: String,
    val state: String? = null,
    val status: String? = null,
    val usage: RunUsage? = null,
    val name: String? = null,
    val decidedAt: String? = null,
    val completedAt: String? = null,
    val reservedCostMicroUnits: Long? = null,
    val runId: String? = null,
)

data class RunDiagnostics(
    val operations: List<RunOperation> = emptyList(),
    val truncated: Boolean = false,
    val context: Map<String, Long>? = null,
    val warnings: List<String> = emptyList(),
)

data class RunOperation(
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

data class InspectionTree(
    val nodes: List<InspectionNode>,
    val usage: RunUsage,
    val partial: Boolean,
)

data class InspectionNode(
    val runId: String,
    val status: String,
    val createdAt: String,
    val usage: RunUsage,
    val completedAt: String? = null,
    val parentRunId: String? = null,
    val model: String? = null,
)

data class RunFeedback(
    val rating: String,
    val reason: String? = null,
)

data class ExperienceSample(
    val stage: String,
    val durationMs: Long,
)

data class InspectionConfiguration(
    val sampleRate: Double = 0.0,
    val inspectionEnabled: Boolean = false,
    val conversationInspectionEnabled: Boolean = false,
    val coverageEnabled: Boolean = false,
)

data class ExperienceCoverage(
    val stage: String,
    val outcome: String,
    val count: Int,
)
