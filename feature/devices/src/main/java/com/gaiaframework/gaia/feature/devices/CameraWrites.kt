package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.domain.features.CameraRepository
import com.gaiaframework.gaia.core.model.CameraAnalysisRequest
import com.gaiaframework.gaia.core.model.CameraSession
import com.gaiaframework.gaia.core.model.CameraStartRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/** Mutations are explicit and serial. Ambiguous creates retain their idempotency key. */
internal class CameraWrites(
    private val repository: CameraRepository,
    private val state: MutableStateFlow<CameraUiState>,
    private val viewerGeneration: () -> Long,
) {
    private var startAttempt: CameraStartRequest? = null

    suspend fun execute(action: CameraAction.Write) {
        when (action) {
            is CameraAction.SessionWrite -> sessionAction(action)
            is CameraAction.RecordingWrite -> recordingAction(action)
            CameraAction.Analyze -> analyze()
        }
    }

    private suspend fun sessionAction(action: CameraAction.SessionWrite) {
        when (action) {
            CameraAction.Start -> start()
            CameraAction.ConfirmStop -> {
                val id = checkNotNull(state.value.stopCandidate)
                updateSession(repository.stop(id))
                state.update { it.copy(stopCandidate = null, viewer = null) }
            }
            CameraAction.Watch -> watch()
            CameraAction.Snapshot -> {
                val snapshot = repository.snapshot(liveSession().id)
                state.update { it.copy(snapshotMediaId = snapshot.mediaId, notice = "Snapshot saved to Library.") }
            }
        }
    }

    private suspend fun start() {
        val current = state.value
        check(current.canStart) { "Choose an online camera and an available profile." }
        val maximum = checkNotNull(current.form.maximumSeconds.toIntOrNull()).also { require(it in 30..86_400) }
        val draft = CameraStartRequest(current.form.deviceId, current.form.sourceId, current.form.profileId, "", maximum)
        val request =
            startAttempt?.takeIf { it.copy(idempotencyKey = "") == draft }
                ?: draft.copy(idempotencyKey = UUID.randomUUID().toString()).also { startAttempt = it }
        val session = repository.start(request)
        startAttempt = null
        updateSession(session)
        state.update { it.copy(selectedId = session.id, recordings = emptyList(), analyses = emptyList()) }
    }

    private suspend fun watch() {
        val generation = viewerGeneration()
        val session = liveSession()
        val grant = repository.viewer(session.id)
        if (generation == viewerGeneration()) state.update { it.copy(viewer = CameraViewerState(session.id, grant)) }
    }

    private suspend fun recordingAction(action: CameraAction.RecordingWrite) {
        val recording =
            when (action) {
                CameraAction.Record -> {
                    val current = state.value
                    check(current.recordings.none { it.active })
                    val seconds = checkNotNull(current.recordingSeconds.toIntOrNull()).also { require(it in 5..86_400) }
                    repository.startRecording(liveSession().id, seconds)
                }
                is CameraAction.FinishRecording -> {
                    check(state.value.recordings.any { it.id == action.id && it.stoppable })
                    repository.stopRecording(action.id)
                }
            }
        state.update { it.copy(recordings = listOf(recording) + it.recordings.filterNot { previous -> previous.id == recording.id }) }
    }

    private suspend fun analyze() {
        val current = state.value
        check(current.capabilities?.visionEnabled == true)
        val form = checkNotNull(current.analysis)
        val prompt = form.prompt.trim().also { require(it.length in 1..8_000) }
        val frames = checkNotNull(form.frameCount.toIntOrNull()).also { require(it in 1..5) }
        val result = repository.analyze(liveSession().id, CameraAnalysisRequest(prompt, frames, form.retainEvidence))
        state.update {
            it.copy(
                analysis = null,
                analyses =
                    listOf(result) +
                        it.analyses.filterNot { previous ->
                            previous.id == result.id
                        },
            )
        }
    }

    private fun liveSession(): CameraSession = checkNotNull(state.value.session).also { check(it.watchable) }

    private fun updateSession(session: CameraSession) {
        state.update { it.copy(sessions = listOf(session) + it.sessions.filterNot { previous -> previous.id == session.id }) }
    }
}
