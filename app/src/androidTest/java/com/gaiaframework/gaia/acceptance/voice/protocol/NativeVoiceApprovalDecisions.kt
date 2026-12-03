package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.domain.voice.VoiceApprovalDecisionStore
import java.util.concurrent.ConcurrentHashMap

/** Isolated fixture metadata; production uses the durable ProtoVoiceApprovalDecisionStore. */
internal class NativeVoiceApprovalDecisions : VoiceApprovalDecisionStore {
    private val values = ConcurrentHashMap<String, String>()

    override suspend fun pending(runId: String): String? = values[runId]

    override suspend fun claim(
        runId: String,
        approvalId: String,
    ): Boolean = values.putIfAbsent(runId, approvalId) == null

    override suspend fun clear(
        runId: String,
        approvalId: String,
    ) {
        values.remove(runId, approvalId)
    }
}
