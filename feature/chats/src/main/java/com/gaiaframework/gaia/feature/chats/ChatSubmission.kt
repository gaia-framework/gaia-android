package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ChatUploadProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job

internal class ChatSubmission(
    private val state: MutableStateFlow<ChatsUiState>,
    private val dependencies: ChatDependencies,
    private val starter: ChatRunStarter,
    private val code: ChatCodeController? = null,
) {
    private var uploadJob: Job? = null

    suspend fun start(
        snapshot: ChatsUiState,
        isCurrent: () -> Boolean,
    ): ChatRunStart {
        val configured = code?.configure(snapshot) ?: snapshot
        val ready = if (configured.pendingUploadCount == 0) configured else upload(configured, isCurrent)
        val started = starter.start(ready)
        if (snapshot.selectedConversationId == null && isCurrent()) code?.admitted(started.conversation)
        return started
    }

    private suspend fun upload(
        snapshot: ChatsUiState,
        isCurrent: () -> Boolean,
    ): ChatsUiState {
        val job = currentCoroutineContext().job
        uploadJob = job
        val ready =
            try {
                val progress: (ChatUploadProgress) -> Unit = { value ->
                    // Part progress arrives from an I/O thread. Recheck the active chat on every update retry.
                    state.update { if (isCurrent()) it.copy(uploadProgress = value) else it }
                }
                snapshot.uploadMedia(dependencies.runs, progress) { saved ->
                    if (isCurrent()) state.update { it.withSavedUpload(saved) }
                }
            } finally {
                if (uploadJob === job) uploadJob = null
                if (isCurrent()) state.update { it.copy(uploadProgress = null) }
            }
        return ready
    }

    fun cancelUpload(): Boolean {
        val job = uploadJob ?: return false
        if (!state.value.uploadingMedia) return false
        job.cancel(CancellationException("Upload stopped. Send again to resume."))
        return true
    }

    suspend fun clearDraft(
        snapshot: ChatsUiState,
        isCurrent: () -> Boolean,
    ) {
        dependencies.drafts.clearSentDraft(snapshot) {
            if (isCurrent()) {
                state.update { it.copy(errorMessage = "Message sent, but the saved draft could not be cleared.") }
            }
        }
    }
}
