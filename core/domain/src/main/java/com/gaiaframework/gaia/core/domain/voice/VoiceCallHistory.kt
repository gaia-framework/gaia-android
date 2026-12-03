package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.model.VoiceCallPage
import com.gaiaframework.gaia.core.model.VoiceCallSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VoiceCallHistoryState(
    val conversationId: String? = null,
    val calls: List<VoiceCallSummary> = emptyList(),
    val nextCursor: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

/** No caption or message is required to discover a call. Navigation fences late reads. */
class VoiceCallHistory(
    private val repository: VoiceRepository?,
) {
    private val mutableState = MutableStateFlow(VoiceCallHistoryState())
    val state = mutableState.asStateFlow()
    private var request: Job? = null
    private var generation = 0L

    fun clear() {
        generation++
        request?.cancel()
        mutableState.value = VoiceCallHistoryState()
    }

    fun load(
        scope: CoroutineScope,
        conversationId: String,
        older: Boolean,
    ) {
        if (state.value.conversationId != conversationId) clear()
        if (state.value.loading || repository == null) return

        val expected = ++generation
        val cursor = if (older) state.value.nextCursor else null
        mutableState.update { it.copy(conversationId = conversationId, loading = true, error = null) }
        request =
            scope.launch {
                try {
                    runCatching { read(conversationId, cursor) }
                        .onSuccess { publish(expected, it, older) }
                        .onFailure { failed(expected, it) }
                } finally {
                    if (expected == generation) mutableState.update { it.copy(loading = false) }
                }
            }
    }

    private suspend fun read(
        conversationId: String,
        cursor: String?,
    ): VoiceCallPage {
        val page = requireNotNull(repository).sessions(conversationId, cursor)

        require(page.sessions.all { it.conversationId == conversationId }) { "Call ownership mismatch" }

        return page
    }

    private fun failed(
        expected: Long,
        error: Throwable,
    ) {
        if (error is CancellationException) throw error
        if (expected == generation) mutableState.update { it.copy(error = "Call history is temporarily unavailable.") }
    }

    private fun publish(
        expected: Long,
        page: VoiceCallPage,
        older: Boolean,
    ) {
        if (expected != generation) return
        mutableState.update {
            it.copy(
                calls = (if (older) it.calls + page.sessions else page.sessions).distinctBy(VoiceCallSummary::sessionId),
                nextCursor = page.nextCursor,
            )
        }
    }
}
