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
) {
    private var uploadJob: Job? = null

    suspend fun start(
        snapshot: ChatsUiState,
        isCurrent: () -> Boolean,
    ): ChatRunStart {
        if (snapshot.pendingUploadCount == 0) return starter.start(snapshot)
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
        return starter.start(ready)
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
