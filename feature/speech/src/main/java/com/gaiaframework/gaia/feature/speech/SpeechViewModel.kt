package com.gaiaframework.gaia.feature.speech

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.model.SpeechClip
import com.gaiaframework.gaia.core.model.SpeechModel
import com.gaiaframework.gaia.core.model.SpeechVoice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SpeechUiState(
    val voices: List<SpeechVoice> = emptyList(),
    val clips: List<SpeechClip> = emptyList(),
    val text: String = "",
    val selectedVoiceId: String? = null,
    val model: String = "",
    val models: List<SpeechModel> = emptyList(),
    val modelPreferences: Map<String, String> = emptyMap(),
    val instructions: String = "",
    val isLoading: Boolean = true,
    val isGenerating: Boolean = false,
    val playbackActive: Boolean = false,
    val errorMessage: String? = null,
) {
    val provider: String? get() = voices.firstOrNull { it.id == selectedVoiceId }?.provider
    val availableModels: List<SpeechModel> get() = models.filter { it.provider == provider }
}

sealed interface SpeechAction {
    data class SetText(
        val value: String,
    ) : SpeechAction

    data class SelectVoice(
        val id: String,
    ) : SpeechAction

    data class SetModel(
        val value: String,
    ) : SpeechAction

    data class SetInstructions(
        val value: String,
    ) : SpeechAction

    data object Generate : SpeechAction

    data object CancelGeneration : SpeechAction

    data class Play(
        val id: String,
    ) : SpeechAction

    data object Stop : SpeechAction

    data class Rename(
        val id: String,
        val name: String,
    ) : SpeechAction

    data class Delete(
        val id: String,
    ) : SpeechAction

    data object Clear : SpeechAction

    data object Refresh : SpeechAction
}

@HiltViewModel
class SpeechViewModel
    @Inject
    constructor(
        private val repository: SpeechRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(SpeechUiState())
        val state: StateFlow<SpeechUiState> = mutableState.asStateFlow()
        private var generation: Job? = null

        init {
            refresh()
            viewModelScope.launch {
                repository.playbackActive.collect { active -> mutableState.update { it.copy(playbackActive = active) } }
            }
        }

        suspend fun prepareExport(id: String): SpeechClip? = runCatching { repository.export(id) }.onFailure(::showError).getOrNull()

        fun onAction(action: SpeechAction) {
            when (action) {
                is SpeechAction.SetText,
                is SpeechAction.SelectVoice,
                is SpeechAction.SetModel,
                is SpeechAction.SetInstructions,
                -> updateInput(action)
                SpeechAction.Generate -> generate()
                SpeechAction.CancelGeneration -> cancelGeneration()
                SpeechAction.Refresh -> refresh()
                else -> updateClip(action)
            }
        }

        private fun updateInput(action: SpeechAction) {
            if (mutableState.value.isGenerating) return
            mutableState.update { state ->
                when (action) {
                    is SpeechAction.SetText -> state.copy(text = action.value)
                    is SpeechAction.SelectVoice -> {
                        val provider = state.voices.firstOrNull { it.id == action.id }?.provider
                        val saved = state.modelPreferences[provider]
                        state.copy(selectedVoiceId = action.id, model = selectedModel(state.models, provider, saved))
                    }
                    is SpeechAction.SetModel -> selectModel(state, action.value)
                    is SpeechAction.SetInstructions -> state.copy(instructions = action.value)
                    else -> state
                }
            }
            if (action is SpeechAction.SetModel) {
                val state = mutableState.value
                state.provider?.takeIf(String::isNotBlank)?.let { provider ->
                    runRepository { repository.selectModel(provider, state.model) }
                }
            }
        }

        private fun updateClip(action: SpeechAction) {
            when (action) {
                is SpeechAction.Play -> runRepository { repository.play(action.id) }
                SpeechAction.Stop -> runRepository { repository.stop() }
                is SpeechAction.Rename -> runAndRefresh { repository.rename(action.id, action.name) }
                is SpeechAction.Delete -> runAndRefresh { repository.delete(action.id) }
                SpeechAction.Clear -> runAndRefresh { repository.clear() }
                else -> error("Unexpected speech action: $action")
            }
        }

        private fun refresh() {
            viewModelScope.launch {
                mutableState.update { it.copy(isLoading = true, errorMessage = null) }
                runCatching {
                    val voices = repository.voices()
                    val clips = repository.clips()
                    val models = repository.models()
                    val preferences = repository.modelPreferences()
                    mutableState.update { current ->
                        val voiceId = current.selectedVoiceId ?: voices.firstOrNull()?.id
                        val provider = voices.firstOrNull { it.id == voiceId }?.provider
                        val selected = preferences[provider]
                        current.copy(
                            voices = voices,
                            clips = clips,
                            selectedVoiceId = voiceId,
                            models = models,
                            modelPreferences = preferences,
                            model = selectedModel(models, provider, selected),
                            isLoading = false,
                        )
                    }
                }.onFailure(::showError)
            }
        }

        private fun generate() {
            val state = mutableState.value
            if (state.isGenerating) return
            val voice = state.voices.firstOrNull { it.id == state.selectedVoiceId }
            if (voice == null) {
                mutableState.update { it.copy(errorMessage = "Choose a GAIA voice first.") }
                return
            }
            mutableState.update { it.copy(isGenerating = true, errorMessage = null) }
            generation =
                viewModelScope.launch {
                    runCatching {
                        repository.synthesize(
                            text = state.text,
                            voiceName = voice.name,
                            provider = voice.provider,
                            model = state.model.takeIf(String::isNotBlank),
                            instructions = state.instructions,
                        )
                    }.onSuccess {
                        mutableState.update { current ->
                            current.copy(clips = repository.clips(), isGenerating = false)
                        }
                    }.onFailure(::showError)
                }
        }

        private fun selectModel(
            state: SpeechUiState,
            value: String,
        ): SpeechUiState {
            val provider = state.provider?.takeIf(String::isNotBlank) ?: return state
            if (value.isNotEmpty() && state.availableModels.none { it.id == value }) return state
            val preferences = if (value.isBlank()) state.modelPreferences - provider else state.modelPreferences + (provider to value)

            return state.copy(model = value, modelPreferences = preferences)
        }

        private fun cancelGeneration() {
            generation?.cancel()
            generation = null
            mutableState.update { it.copy(isGenerating = false) }
        }

        private fun runAndRefresh(block: suspend () -> Unit) {
            viewModelScope.launch {
                runCatching { block() }
                    .onSuccess { mutableState.update { it.copy(clips = repository.clips(), errorMessage = null) } }
                    .onFailure(::showError)
            }
        }

        private fun runRepository(block: suspend () -> Unit) {
            viewModelScope.launch { runCatching { block() }.onFailure(::showError) }
        }

        private fun showError(error: Throwable) {
            if (error is CancellationException) throw error
            mutableState.update {
                it.copy(
                    isLoading = false,
                    isGenerating = false,
                    errorMessage = error.message ?: "Speech is temporarily unavailable.",
                )
            }
        }
    }

private fun selectedModel(
    models: List<SpeechModel>,
    provider: String?,
    selected: String?,
): String = models.firstOrNull { it.provider == provider && it.id == selected }?.id.orEmpty()
