package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class VoiceSubagentActivity(
    val workers: List<Subagent> = emptyList(),
    val error: String? = null,
) {
    val needsAttention: Boolean get() =
        error != null ||
            workers.any { it.needsApprovalReview }
}

/** Per-call, memory-only child observations; authority stays on the accepted parent and child Runs. */
internal class VoiceSubagentReview(
    private val repository: SubagentRepository,
    private val state: MutableStateFlow<VoiceReviewState>,
    private val currentSession: () -> String?,
) {
    suspend fun refresh(
        parent: RunRecovery,
        expectedSession: String,
    ) {
        val id = parent.run.id
        val prior = state.value.subagents[id]
        if (settled(parent, prior)) return
        try {
            val workers = allWorkers(id)
            if (currentSession() == expectedSession) {
                state.update {
                    it.copy(subagents = it.subagents + (id to VoiceSubagentActivity(workers.distinctBy(Subagent::id))))
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (currentSession() == expectedSession) {
                state.update {
                    val retained = it.subagents[id] ?: VoiceSubagentActivity()
                    it.copy(
                        subagents =
                            it.subagents + (id to retained.copy(error = "Child activity could not be refreshed. Open it to recover.")),
                    )
                }
            }
        }
    }

    private fun settled(
        parent: RunRecovery,
        prior: VoiceSubagentActivity?,
    ): Boolean {
        if (prior == null || prior.error != null) return false
        val terminal = parent.run.status in setOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED)
        return terminal && prior.workers.all { it.state == "closed" }
    }

    private suspend fun allWorkers(id: String): List<Subagent> =
        buildList {
            val cursors = mutableSetOf<String>()
            var cursor: String? = null
            do {
                val page = repository.list(id, cursor)
                require(page.items.all { it.parentRunId == id }) { "Child work belongs to a different accepted task." }
                addAll(page.items)
                cursor = page.nextCursor
                require(cursor == null || cursors.add(cursor)) { "Child pagination did not advance." }
            } while (cursor != null)
        }
}
