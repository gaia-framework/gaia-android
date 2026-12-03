package com.gaiaframework.gaia.feature.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.CameraRepository
import com.gaiaframework.gaia.core.domain.features.ConnectedDeviceRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CameraViewModel
    @Inject
    constructor(
        private val repository: CameraRepository,
        private val devices: ConnectedDeviceRepository,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(CameraUiState())
        val state = mutable.asStateFlow()
        private var read: Job? = null
        private var poll: Job? = null
        private var generation = 0L
        private var viewerGeneration = 0L
        private var entered = false
        private val writes = CameraWrites(repository, mutable) { viewerGeneration }

        init {
            refresh(true)
        }

        fun onAction(action: CameraAction) {
            when (action) {
                is CameraAction.Write -> write(action)
                CameraAction.Refresh -> refresh(true)
                is CameraAction.Local -> local(action)
            }
        }

        private fun local(action: CameraAction.Local) {
            when (action) {
                CameraAction.Resume -> resume()
                CameraAction.Pause -> pause()
                CameraAction.CloseViewer -> closeViewer()
                CameraAction.ViewerFailed -> mutable.update { it.copy(viewer = it.viewer?.copy(error = true)) }
                else -> if (state.value.busy == null) edit(action)
            }
        }

        private fun edit(action: CameraAction.Local) {
            when (action) {
                is CameraAction.Enter -> enter(action.deviceId)
                is CameraAction.Edit -> editStart(action.form)
                is CameraAction.Select -> select(action.id)
                CameraAction.Back -> select(null)
                is CameraAction.RequestStop -> mutable.update { it.copy(stopCandidate = action.id) }
                CameraAction.DismissStop -> mutable.update { it.copy(stopCandidate = null) }
                else -> editDetails(action)
            }
        }

        private fun enter(deviceId: String?) {
            if (entered) return
            entered = true
            mutable.update { it.copy(form = it.normalizedForm(CameraStartForm(deviceId = deviceId.orEmpty()))) }
        }

        private fun editStart(form: CameraStartForm) {
            mutable.update {
                val clean =
                    when {
                        form.deviceId != it.form.deviceId -> form.copy(sourceId = "", profileId = "")
                        form.sourceId != it.form.sourceId -> form.copy(profileId = "")
                        else -> form
                    }
                it.copy(form = it.normalizedForm(clean), error = null)
            }
        }

        private fun editDetails(action: CameraAction.Local) {
            when (action) {
                is CameraAction.RecordingDuration -> mutable.update { it.copy(recordingSeconds = action.value, error = null) }
                CameraAction.OpenAnalysis -> mutable.update { it.copy(analysis = CameraAnalysisForm(), error = null) }
                is CameraAction.EditAnalysis -> mutable.update { it.copy(analysis = action.form, error = null) }
                CameraAction.DismissAnalysis -> mutable.update { it.copy(analysis = null) }
                else -> Unit
            }
        }

        private fun select(id: String?) {
            closeViewer()
            mutable.update {
                it.copy(
                    selectedId = id,
                    recordings = emptyList(),
                    analyses = emptyList(),
                    analysis = null,
                    error = null,
                    notice = null,
                    snapshotMediaId = null,
                    stopCandidate = null,
                )
            }
            refresh(false)
        }

        private fun refresh(full: Boolean) {
            if (state.value.busy != null) return
            read?.cancel()
            val expected = ++generation
            if (full) mutable.update { it.copy(loading = true, error = null) }
            read =
                viewModelScope.launch {
                    try {
                        load(full, expected)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        if (generation == expected) {
                            mutable.update {
                                it.copy(
                                    loading = false,
                                    error = "Camera status could not be refreshed. Existing sessions are still shown. Try Refresh.",
                                )
                            }
                        }
                    }
                }
        }

        private suspend fun load(
            full: Boolean,
            expected: Long,
        ) {
            val current = state.value
            val capabilities = if (full) repository.capabilities() else current.capabilities
            val fleet = if (full) devices.devices() else current.devices
            val sessions = repository.sessions().toMutableList()
            val selected = current.selectedId
            if (selected != null && sessions.none { it.id == selected }) sessions += repository.session(selected)
            val recordings = selected?.let { repository.recordings(it) }.orEmpty()
            val analyses = selected?.let { repository.analyses(it) }.orEmpty()
            if (generation != expected) return
            mutable.update { latest ->
                val next =
                    latest.copy(
                        capabilities = capabilities,
                        devices = fleet,
                        sessions = reconcileCameraSessions(latest.sessions, sessions),
                        recordings = reconcileCameraRecordings(latest.recordings, recordings),
                        analyses = analyses,
                        loading = false,
                    )
                next.copy(
                    form = next.normalizedForm(next.form),
                    viewer =
                        next.viewer?.takeIf { viewer ->
                            next.sessions.any { it.id == viewer.sessionId && it.watchable }
                        },
                )
            }
        }

        private fun write(action: CameraAction.Write) {
            if (state.value.busy != null || state.value.loading) return
            read?.cancel()
            generation++
            mutable.update { it.copy(busy = "camera-write", error = null, notice = null) }
            viewModelScope.launch {
                try {
                    writes.execute(action)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    mutable.update {
                        it.copy(
                            error =
                                "The camera action was not confirmed. Refresh status before trying again. " +
                                    "Check the selected source, duration and required fields.",
                        )
                    }
                } finally {
                    mutable.update { it.copy(busy = null) }
                    refresh(false)
                }
            }
        }

        private fun resume() {
            if (poll?.isActive == true) return
            poll =
                viewModelScope.launch {
                    while (isActive) {
                        delay(3_000)
                        if (read?.isActive != true && !state.value.loading) refresh(false)
                    }
                }
        }

        private fun closeViewer() {
            viewerGeneration++
            mutable.update { it.copy(viewer = null) }
        }

        private fun pause() {
            poll?.cancel()
            poll = null
            closeViewer()
        }

        override fun onCleared() {
            pause()
            read?.cancel()
            super.onCleared()
        }
    }

private fun reconcileCameraSessions(
    current: List<com.gaiaframework.gaia.core.model.CameraSession>,
    incoming: List<com.gaiaframework.gaia.core.model.CameraSession>,
) = incoming.map { server ->
    current.firstOrNull { it.id == server.id && it.revision > server.revision } ?: server
}

private fun reconcileCameraRecordings(
    current: List<com.gaiaframework.gaia.core.model.CameraRecording>,
    incoming: List<com.gaiaframework.gaia.core.model.CameraRecording>,
) = incoming.map { server ->
    current.firstOrNull { it.id == server.id && it.revision > server.revision } ?: server
}
