package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.model.VoiceRecording
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Authorized saved-session review has no microphone or provider-session dependency. */
class VoiceSessionHistory(
    private val repository: VoiceRepository,
    private val review: VoiceCallReview,
) {
    private val mutableState = MutableStateFlow(VoiceSessionState())
    private val mutableVisible = MutableStateFlow(false)
    private var loading: Job? = null
    private var binding: Job? = null
    private var generation = 0L
    val state = mutableState.asStateFlow()
    val visible = mutableVisible.asStateFlow()
    val reviewState = review.state

    fun bind(scope: CoroutineScope) {
        binding?.cancel()
        binding = review.bind(scope, state)
    }

    fun open(
        scope: CoroutineScope,
        sessionId: String,
        conversationId: String,
    ) {
        close()
        val current = generation
        mutableVisible.value = true
        loading =
            scope.launch {
                while (isActive && generation == current) {
                    if (!refresh(current, sessionId, conversationId)) return@launch
                    delay(2_000)
                }
            }
    }

    private suspend fun refresh(
        current: Long,
        sessionId: String,
        conversationId: String,
    ): Boolean =
        runCatching { withTimeout(10_000) { load(sessionId, conversationId) } }
            .onSuccess { if (generation == current) mutableState.value = it }
            .onFailure { error ->
                if (error is CancellationException && error !is TimeoutCancellationException) throw error
                if (generation ==
                    current
                ) {
                    mutableState.update { it.copy(error = "Saved voice state could not be loaded. Check access and retry.") }
                }
            }.isSuccess

    private suspend fun load(
        sessionId: String,
        conversationId: String,
    ): VoiceSessionState {
        val snapshot = repository.session(sessionId)

        require(snapshot.sessionId == sessionId && snapshot.conversationId == conversationId)

        val recordings = repository.recordings(sessionId)

        require(recordings.all { it.sessionId == sessionId })

        return VoiceSessionState(
            live = true,
            sessionId = sessionId,
            conversationId = conversationId,
            durationSeconds = snapshot.durationSeconds,
            captions = snapshot.captions.sortedBy { it.index },
            taskRunIds = snapshot.tasks.mapNotNull { it.runId }.distinct(),
            recordings = recordings.sortedWith(compareBy({ it.epoch }, { it.index })),
            recordingStatus = recordingStatus(recordings),
        )
    }

    fun act(
        scope: CoroutineScope,
        action: VoiceReviewAction,
    ) = review.act(scope, action)

    fun close() {
        generation++
        loading?.cancel()
        loading = null
        mutableVisible.value = false
        mutableState.value = VoiceSessionState()
        review.clear()
    }
}

private fun recordingStatus(recordings: List<VoiceRecording>): String =
    when {
        recordings.any { it.status == "finalizing" } -> "finalizing"
        recordings.any { it.status in setOf("partial", "failed") } -> "partial"
        recordings.isEmpty() -> "off"
        else -> "available"
    }
