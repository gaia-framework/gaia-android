package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.model.Run
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Supplementary, memory-only metadata. Its failure never changes chat or recovery controls. */
internal class ConversationRunMetadata(
    private val repository: RunRepository,
    private val state: MutableStateFlow<ChatsUiState>,
) {
    private val request = MutableStateFlow(Request())
    private var hydratedConversation: String? = null
    private var consumedRevision = -1L

    fun start(scope: CoroutineScope) {
        scope.launch {
            request.collectLatest { value ->
                value.conversationId?.let {
                    refreshVisible(
                        it,
                        value.runId.takeUnless { consumedRevision == value.revision },
                        value.revision,
                    )
                }
            }
        }
    }

    fun show(conversationId: String?) {
        request.update { it.copy(conversationId = conversationId) }
    }

    fun onRecovery(
        run: Run,
        resumeEvents: Boolean,
    ) {
        // History can finish loading before discovery supplies the active run.
        if (resumeEvents && run.isActive) refresh(run.id)
    }

    fun refresh(
        runId: String? = null,
        history: Boolean = false,
    ) {
        if (history) hydratedConversation = null
        request.update { it.copy(runId = runId, revision = it.revision + 1) }
    }

    private suspend fun refreshVisible(
        conversationId: String,
        requestedId: String?,
        revision: Long,
    ) {
        if (hydratedConversation != conversationId) {
            val history = retryMetadata { repository.conversationRuns(conversationId) }
            if (history != null) {
                merge(conversationId, history)
                hydratedConversation = conversationId
            }
        }
        var forcedId = requestedId
        var failures = 0
        while (failures < MAX_FAILURES) {
            val ids = activeIds(forcedId)
            if (ids.isEmpty()) return
            val failed =
                refreshIds(conversationId, ids) { id ->
                    if (id == forcedId) {
                        forcedId = null
                        consumedRevision = revision
                    }
                }
            failures = if (failed) failures + 1 else 0
            // Only active IDs are refreshed; local row ticks never cause HTTP requests.
            delay(RETRY_MILLIS * (1L shl failures.coerceAtMost(3)))
        }
    }

    private fun activeIds(forcedId: String?): Set<String> {
        val snapshot = state.value
        val unresolved = snapshot.activeRunId?.takeUnless { id -> snapshot.runs.any { it.id == id && it.isTerminal } }
        return snapshot.runs
            .filter { it.isActive }
            .map(Run::id)
            .toSet() + listOfNotNull(unresolved, forcedId)
    }

    private suspend fun refreshIds(
        conversationId: String,
        ids: Set<String>,
        resolved: (String) -> Unit,
    ): Boolean {
        var failed = false
        for (id in ids) {
            val run = metadata { repository.run(id) }
            if (run == null || run.id != id || run.conversationId != conversationId) {
                failed = true
            } else {
                merge(conversationId, listOf(run))
                resolved(id)
            }
        }
        return failed
    }

    private fun merge(
        conversationId: String,
        incoming: List<Run>,
    ) {
        state.update { current ->
            if (current.selectedConversationId != conversationId) {
                current
            } else {
                incoming.filter { it.conversationId == conversationId }.fold(current) { value, run -> value.withRunMetadata(run) }
            }
        }
    }

    private suspend fun <T> retryMetadata(block: suspend () -> T): T? {
        repeat(MAX_FAILURES) { attempt ->
            metadata(block)?.let { return it }
            if (attempt < MAX_FAILURES - 1) delay(RETRY_MILLIS * (1L shl attempt))
        }
        return null
    }

    private suspend fun <T> metadata(block: suspend () -> T): T? =
        runCatching { block() }.getOrElse { error ->
            if (error is CancellationException) throw error
            // Timing is supplementary; retain the last authoritative snapshot on failure.
            null
        }

    private data class Request(
        val conversationId: String? = null,
        val runId: String? = null,
        val revision: Long = 0,
    )

    private companion object {
        const val MAX_FAILURES = 4
        const val RETRY_MILLIS = 2000L
    }
}

internal fun ChatsUiState.withRunMetadata(run: Run): ChatsUiState {
    val previous = runs.firstOrNull { it.id == run.id }
    if (previous?.isTerminal == true && !run.isTerminal) return this
    val merged =
        run.copy(
            createdAt = run.createdAt ?: previous?.createdAt,
            completedAt = run.completedAt ?: previous?.completedAt,
            resultMessageId = run.resultMessageId ?: previous?.resultMessageId,
            triggerMessageId = run.triggerMessageId ?: previous?.triggerMessageId,
        )
    return copy(runs = runs.filterNot { it.id == run.id } + merged)
}
