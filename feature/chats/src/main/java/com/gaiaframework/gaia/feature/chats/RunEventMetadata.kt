package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal fun ChatsUiState.withRunEventMetadata(
    event: String,
    payload: JsonObject?,
): ChatsUiState {
    val id = activeRunId ?: presentationRunId ?: return this
    val previous = runs.firstOrNull { it.id == id } ?: Run(id, selectedConversationId ?: return this, RunStatus.UNKNOWN)
    return withRunMetadata(
        previous.copy(
            status = event.runStatus(previous.status),
            statusDetail = event.statusDetail(payload, previous.statusDetail),
            completedAt = payload.metadataString("completedAt") ?: previous.completedAt,
            resultMessageId = payload.metadataString("resultMessageId") ?: previous.resultMessageId,
        ),
    )
}

private fun JsonObject?.metadataString(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull

private fun String.runStatus(previous: RunStatus): RunStatus =
    when (this) {
        "run.completed" -> RunStatus.COMPLETED
        "run.failed", "error" -> RunStatus.FAILED
        "run.cancelled" -> RunStatus.CANCELLED
        "run.started", "run.resumed", "run.waiting_for_budget", "run.recovery_required" -> RunStatus.RUNNING
        else -> previous
    }

private fun String.statusDetail(
    payload: JsonObject?,
    previous: String?,
): String? =
    when (this) {
        "run.cancel_requested" -> "cancelling"
        "run.waiting_for_budget" -> "waiting_for_budget"
        "run.recovery_required" -> "waiting_for_recovery"
        "approval.required" -> "waiting_for_approval"
        "approval.approved", "run.started", "run.resumed" -> null
        else -> payload.metadataString("statusDetail") ?: previous
    }
