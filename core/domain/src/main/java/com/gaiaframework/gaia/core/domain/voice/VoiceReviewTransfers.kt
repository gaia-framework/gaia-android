package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.features.MediaRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Cancellable exports belong to the selected call's review, not to its audio or Run lifecycle. */
internal class VoiceReviewTransfers(
    private val media: MediaRepository,
    private val voices: VoiceRepository?,
    private val state: MutableStateFlow<VoiceReviewState>,
    private val identity: () -> String?,
    private val reportFailure: (Throwable, String, String) -> Unit,
) {
    private var exportJob: Job? = null
    private var artifactJob: Job? = null

    fun cancel() {
        exportJob?.cancel()
        artifactJob?.cancel()
    }

    fun act(
        scope: CoroutineScope,
        action: VoiceReviewAction.Transfer,
    ) {
        when (action) {
            is VoiceReviewAction.OpenArtifact -> openArtifact(scope, action)
            VoiceReviewAction.ArtifactOpened -> state.update { it.copy(artifact = null) }
            is VoiceReviewAction.Export -> export(scope, action)
            VoiceReviewAction.CancelExport -> exportJob?.cancel()
        }
    }

    private fun export(
        scope: CoroutineScope,
        action: VoiceReviewAction.Export,
    ) {
        val expected = identity() ?: return

        if (expected != action.sessionId || state.value.exporting || voices == null) return
        state.update { it.copy(exporting = true, error = null) }
        exportJob =
            scope.launch {
                try {
                    runCatching { voices.exportRecordings(expected, action.kind, action.destination) }
                        .onFailure { reportFailure(it, expected, "Recording export failed. Retry to create a complete archive.") }
                } finally {
                    if (identity() == expected) state.update { it.copy(exporting = false) }
                }
            }
    }

    private fun openArtifact(
        scope: CoroutineScope,
        action: VoiceReviewAction.OpenArtifact,
    ) {
        val expected = identity() ?: return
        val task = state.value.tasks.firstOrNull { it.run.id == action.runId } ?: return

        if (state.value.openingArtifact || task.partialContent.none { it.mediaId == action.mediaId }) return
        state.update { it.copy(openingArtifact = true, artifact = null, error = null) }
        artifactJob =
            scope.launch {
                try {
                    runCatching { media.export(action.mediaId) }
                        .onSuccess { artifact -> if (identity() == expected) state.update { it.copy(artifact = artifact) } }
                        .onFailure { reportFailure(it, expected, "The task file could not be opened. Retry to refresh access.") }
                } finally {
                    if (identity() == expected) state.update { it.copy(openingArtifact = false) }
                }
            }
    }
}
