package com.gaiaframework.gaia.core.model

data class ConversationInspection(
    val conversationId: String,
    val turns: List<InspectionTurn>,
    val usage: RunUsage,
    val childUsage: RunUsage,
    val models: List<ModelActivity>,
    val toolCalls: Long,
    val childRuns: Long,
    val modelSwitches: Long,
    val partial: Boolean,
    val nextBefore: String? = null,
)

data class InspectionTurn(
    val runId: String,
    val status: String,
    val createdAt: String,
    val toolCalls: Long,
    val childRuns: Long,
    val usage: RunUsage,
    val completedAt: String? = null,
    val model: String? = null,
    val historyMessages: Long? = null,
    val inputContextTokens: Long? = null,
    val versions: RunVersions? = null,
    val team: TeamTurnSummary? = null,
)

data class ModelActivity(
    val usage: RunUsage,
    val model: String? = null,
)

data class RunVersions(
    val instructions: String? = null,
    val tools: String? = null,
    val settings: String? = null,
    val agent: String? = null,
    val release: String? = null,
)
