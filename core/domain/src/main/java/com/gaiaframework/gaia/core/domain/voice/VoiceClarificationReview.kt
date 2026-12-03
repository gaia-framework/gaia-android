package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/** Persists opaque hold/command identities before submission; answer text stays in memory. */
internal class VoiceClarificationReview(
    private val runs: RunRepository,
    private val decisions: VoiceApprovalDecisionStore,
    private val state: MutableStateFlow<VoiceReviewState>,
    private val session: () -> String?,
) {
    suspend fun answer(
        action: VoiceReviewAction.Answer,
        fresh: RunRecovery,
        viewed: RunRecovery,
        expected: String,
    ) {
        val context = fresh.voiceContext

        check(context != null && fresh.needsVoiceClarification() && context == viewed.voiceContext) {
            "The question changed. Review its current details."
        }

        val commandId = UUID.randomUUID().toString()
        val marker = JsonObject(mapOf("identity" to JsonPrimitive(context.identity), "commandId" to JsonPrimitive(commandId))).toString()

        check(decisions.claim("clarification:" + action.runId, marker)) {
            "Your previous answer is awaiting confirmation."
        }
        requireSession(expected)
        state.update { it.copy(unconfirmedAnswers = it.unconfirmedAnswers + action.runId) }

        val text = action.text.trim()
        runs.answerVoiceClarification(context, text, commandId)
        requireSession(expected)
        state.update {
            if (it.answerDrafts[action.runId]?.trim() == text) {
                it.copy(answerDrafts = it.answerDrafts - action.runId)
            } else {
                it
            }
        }
    }

    suspend fun reconcile(
        recovery: RunRecovery,
        expected: String,
    ) {
        val prior = state.value.tasks.firstOrNull { it.run.id == recovery.run.id }

        if (prior != null && prior.latestSequence > recovery.latestSequence) return

        val key = "clarification:" + recovery.run.id
        val marker = decisions.pending(key)
        val submission = readSubmission(marker)
        val failed = submission.matchesFailure(recovery)
        val resolved = !recovery.needsVoiceClarification() || recovery.voiceContext?.identity != submission.identity || failed

        if (marker != null && resolved) decisions.clear(key, marker)
        requireSession(expected)
        updateAnswerState(recovery.run.id, marker == null || resolved, failed)
    }

    private fun updateAnswerState(
        runId: String,
        settled: Boolean,
        failed: Boolean,
    ) {
        state.update {
            it.copy(
                error =
                    if (failed) {
                        "GAIA could not interpret the previous answer. Review the question and send a new answer."
                    } else {
                        it.error
                    },
                unconfirmedAnswers = if (settled) it.unconfirmedAnswers - runId else it.unconfirmedAnswers + runId,
            )
        }
    }

    private data class Submission(
        val identity: String?,
        val commandId: String?,
    ) {
        fun matchesFailure(recovery: RunRecovery): Boolean =
            !commandId.isNullOrBlank() &&
                recovery.voiceContext?.identity == identity &&
                recovery.voiceContext?.answerFailure?.commandId == commandId
    }

    private fun readSubmission(marker: String?): Submission {
        val json = marker?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }

        return Submission(
            identity = json?.get("identity")?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() } ?: marker,
            commandId = json?.get("commandId")?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() },
        )
    }

    private fun requireSession(expected: String) {
        if (session() != expected) throw CancellationException("Voice review changed")
    }
}

fun RunRecovery.needsVoiceClarification(): Boolean =
    voiceContext?.isValid == true &&
        run.status !in setOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED)
