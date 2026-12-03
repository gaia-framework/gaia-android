package com.gaiaframework.gaia.core.model

data class VoiceCallSummary(
    val sessionId: String,
    val conversationId: String,
    val startedAt: Long,
    val status: String,
)

data class VoiceCallPage(
    val sessions: List<VoiceCallSummary> = emptyList(),
    val nextCursor: String? = null,
)
