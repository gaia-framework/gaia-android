package com.gaiaframework.gaia.feature.transcription

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.LiveTranscriptionFactory
import com.gaiaframework.gaia.core.domain.features.MAX_AUDIO_BYTES
import com.gaiaframework.gaia.core.domain.features.TranscriptionAudioInput
import com.gaiaframework.gaia.core.domain.features.TranscriptionRepository
import com.gaiaframework.gaia.core.model.TranscriptionAudio
import com.gaiaframework.gaia.core.model.TranscriptionResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject

@HiltViewModel
class TranscriptionViewModel
    @Inject
    constructor(
        private val repository: TranscriptionRepository,
        private val audio: TranscriptionAudioInput,
        factory: LiveTranscriptionFactory,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(TranscriptionUiState())
        val state = mutable.asStateFlow()
        private var operation: Job? = null
        private val live = TranscriptionLiveSession(factory, audio)

        init {
            refresh()
        }

        fun onAction(action: TranscriptionAction) {
            when (action) {
                TranscriptionAction.Cancel -> cancel()
                TranscriptionAction.Stop -> stop()
                TranscriptionAction.Commit -> if (state.value.phase == TranscriptPhase.Listening) runCatching { live.commit() }
                else -> if (!state.value.busy) idleAction(action)
            }
        }

        private fun idleAction(action: TranscriptionAction) {
            when (action) {
                TranscriptionAction.Refresh -> refresh()
                is TranscriptionAction.Edit -> edit(action.form)
                is TranscriptionAction.Import -> importAudio(action.reference)
                TranscriptionAction.Record -> record()
                TranscriptionAction.Start -> start()
                is TranscriptionAction.PlatformError -> mutable.update { it.copy(error = action.message) }
                else -> Unit
            }
        }

        private fun edit(form: TranscriptionForm) {
            val current = state.value
            val changedMode = current.form.live != form.live
            val selected = if (changedMode) defaultModel(form.live) else form.modelId
            val next =
                if (selected != current.form.modelId ||
                    changedMode
                ) {
                    TranscriptionForm(live = form.live, modelId = selected)
                } else {
                    form
                }
            mutable.update { it.copy(form = next, error = null) }
        }

        private fun defaultModel(liveMode: Boolean): String {
            val current = state.value
            val preferred = if (liveMode) current.capabilities?.liveDefault else current.capabilities?.fileDefault
            val available = current.copy(form = current.form.copy(live = liveMode)).models
            return available.firstOrNull { it.id == preferred }?.id ?: available.firstOrNull()?.id.orEmpty()
        }

        private fun refresh() {
            if (operation?.isActive == true) return
            mutable.update { it.copy(loading = true, error = null) }
            operation =
                viewModelScope.launch {
                    try {
                        val caps = repository.capabilities()
                        mutable.update { it.copy(capabilities = caps, loading = false) }
                        if (state.value.model == null) {
                            mutable.update { it.copy(form = it.form.copy(modelId = defaultModel(it.form.live))) }
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        mutable.update { it.copy(loading = false, error = "Transcription models could not be loaded. Try Refresh.") }
                    }
                }
        }

        private fun importAudio(reference: String) =
            launchOperation(TranscriptPhase.Importing) {
                val imported = audio.importAudio(reference, state.value.model?.maxUploadBytes ?: MAX_AUDIO_BYTES)
                mutable.update { it.copy(audio = imported, phase = TranscriptPhase.Idle) }
            }

        private fun record() =
            launchOperation(TranscriptPhase.Recording) {
                val pcm = ByteArrayOutputStream()
                audio.microphone().collect { bytes ->
                    val accepted = minOf(bytes.size, MAX_NOTE_BYTES - pcm.size())
                    if (accepted > 0) pcm.write(bytes, 0, accepted)
                    if (pcm.size() >= MAX_NOTE_BYTES) audio.stop()
                    mutable.update { it.copy(elapsedSeconds = pcm.size() / 48_000L) }
                }
                check(pcm.size() > 0) { "No microphone audio was recorded." }
                val wav = wavAudio(pcm.toByteArray())
                mutable.update { it.copy(audio = wav, phase = TranscriptPhase.Idle) }
            }

        private fun start() {
            val current = state.value
            if (current.loading) return
            if (current.model == null) return
            val invalid = current.validationError()
            if (invalid != null) {
                mutable.update { it.copy(error = invalid) }
                return
            }
            mutable.update {
                it.copy(
                    result = TranscriptionResult(),
                    provisional = false,
                    elapsedSeconds = 0,
                    provisionalText = "",
                    resultModelId = current.form.modelId,
                    resultLive = current.form.live,
                )
            }
            if (current.form.live) {
                launchOperation(TranscriptPhase.Connecting) { live.run(current) { mutable.update(it) } }
            } else {
                transcribeFile(current)
            }
        }

        private fun transcribeFile(current: TranscriptionUiState) =
            launchOperation(TranscriptPhase.Transcribing) {
                val stream =
                    !current.requiresCompletedFile &&
                        "file-stream" in current.model?.modes.orEmpty() &&
                        (current.form.streamFile || "file" !in current.model?.modes.orEmpty())
                repository.transcribe(checkNotNull(current.audio), current.options(), stream).collect { result ->
                    mutable.update { it.copy(result = result, provisional = true) }
                }
                mutable.update { it.copy(phase = TranscriptPhase.Completed, provisional = false) }
            }

        private fun launchOperation(
            phase: TranscriptPhase,
            block: suspend () -> Unit,
        ) {
            if (operation?.isActive == true || state.value.busy) return
            mutable.update { it.copy(phase = phase, error = null, elapsedSeconds = 0) }
            operation =
                viewModelScope.launch {
                    try {
                        block()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        mutable.update {
                            it.copy(
                                phase = TranscriptPhase.Incomplete,
                                error =
                                    "This operation could not finish. Check the audio, model and connection, then try again. " +
                                        "Received text is still available.",
                            )
                        }
                    } finally {
                        audio.stop()
                    }
                }
        }

        private fun stop() {
            when (state.value.phase) {
                TranscriptPhase.Recording -> audio.stop()
                TranscriptPhase.Listening -> {
                    mutable.update { it.copy(phase = TranscriptPhase.Finalizing) }
                    live.stop()
                }
                else -> Unit
            }
        }

        private fun cancel() {
            audio.stop()
            live.close()
            operation?.cancel()
            operation = null
            mutable.update {
                it.copy(
                    loading = false,
                    phase = if (it.busy) TranscriptPhase.Incomplete else it.phase,
                    error = if (it.busy) "Stopped. Received text may be incomplete." else it.error,
                )
            }
        }

        override fun onCleared() {
            cancel()
            super.onCleared()
        }

        private companion object {
            const val MAX_NOTE_BYTES = 60 * 48_000
        }
    }

private fun wavAudio(pcm: ByteArray): TranscriptionAudio {
    val header =
        ByteBuffer
            .allocate(44)
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply {
                put("RIFF".toByteArray())
                putInt(pcm.size + 36)
                put("WAVEfmt ".toByteArray())
                putInt(16)
                putShort(1)
                putShort(1)
                putInt(24_000)
                putInt(48_000)
                putShort(2)
                putShort(16)
                put("data".toByteArray())
                putInt(pcm.size)
            }.array()
    return TranscriptionAudio("voice-note.wav", "audio/wav", header + pcm, pcm.size / 48_000.0)
}
