package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class ConversationInspectionDto(
    val conversationId: String,
    val turns: List<InspectionTurnDto>,
    val usage: RunUsageDto,
    val childUsage: RunUsageDto,
    val models: List<ModelActivityDto>,
    val toolCalls: Long,
    val childRuns: Long,
    val modelSwitches: Long,
    val partial: Boolean,
    val nextBefore: String? = null,
)

@Serializable
data class InspectionTurnDto(
    val runId: String,
    val status: String,
    val createdAt: String,
    val toolCalls: Long,
    val childRuns: Long,
    val usage: RunUsageDto,
    val completedAt: String? = null,
    val model: String? = null,
    val historyMessages: Long? = null,
    val inputContextTokens: Long? = null,
    val versions: RunVersionsDto? = null,
    val team: TeamTurnSummaryDto? = null,
)

@Serializable
data class ModelActivityDto(
    val usage: RunUsageDto,
    val model: String? = null,
)

@Serializable
data class RunVersionsDto(
    val instructions: String? = null,
    val tools: String? = null,
    val settings: String? = null,
    val agent: String? = null,
    val release: String? = null,
)
