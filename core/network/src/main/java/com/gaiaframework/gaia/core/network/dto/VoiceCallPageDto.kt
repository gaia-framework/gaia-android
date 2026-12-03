package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class VoiceCallSummaryDto(
    val sessionId: String,
    val conversationId: String,
    val startedAt: Long,
    val status: String,
)

@Serializable
data class VoiceCallPageDto(
    val sessions: List<VoiceCallSummaryDto> = emptyList(),
    val nextCursor: String? = null,
)
