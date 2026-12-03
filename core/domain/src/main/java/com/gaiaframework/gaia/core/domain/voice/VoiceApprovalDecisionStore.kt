package com.gaiaframework.gaia.core.domain.voice

/** Only opaque Run/approval identities are durable; arguments, tokens and content are never stored here. */
interface VoiceApprovalDecisionStore {
    suspend fun pending(runId: String): String?

    suspend fun claim(
        runId: String,
        approvalId: String,
    ): Boolean

    suspend fun clear(
        runId: String,
        approvalId: String,
    )
}
