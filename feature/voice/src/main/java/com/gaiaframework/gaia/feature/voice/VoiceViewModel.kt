package com.gaiaframework.gaia.feature.voice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.TeamPresetState
import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceCallReview
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.domain.voice.VoiceRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.domain.voice.control
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.PresentationTool
import com.gaiaframework.gaia.core.model.RealtimeProvider
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.allowedChatTools
import com.gaiaframework.gaia.core.model.resolveVoiceModel
import com.gaiaframework.gaia.core.model.voiceModels
import com.gaiaframework.gaia.core.model.voiceTools
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

data class VoiceUiState(
    val providers: List<RealtimeProvider> = emptyList(),
    val models: List<VoiceModel> = emptyList(),
    val selectedProvider: String = "",
    val selectedModel: String = "",
    val selectedVoice: String = "",
    val delegationMode: String? = null,
    val teamCatalog: AgentTeamCatalog? = null,
    val teamPresetId: String? = null,
    val teamSelected: Boolean = false,
    val instructions: String = "",
    val conversationId: String = "",
    val completedTranslation: TranslationText? = null,
    val targetLanguage: String = "es",
    val noiseReductionEnabled: Boolean = true,
    val playTranslatedAudio: Boolean = true,
    val loading: Boolean = true,
    val isExporting: Boolean = false,
    val export: MediaExport? = null,
    val error: String? = null,
) {
    internal val teams get() = TeamPresetState(teamCatalog)
    val canChooseTeam: Boolean
        get() = model?.isLive == true && model?.delegatedWork == true && conversationId.isBlank() && teamCatalog?.enabled == true
    val provider: RealtimeProvider?
        get() = providers.firstOrNull { it.name == selectedProvider }
    val model: VoiceModel?
        get() = models.firstOrNull { it.provider == selectedProvider && it.providerModel == selectedModel }
}

sealed interface VoiceAction {
    sealed interface Local : VoiceAction

    sealed interface Session : VoiceAction

    data class SelectProvider(
        val name: String,
    ) : VoiceAction

    data class SelectTeam(
        val enabled: Boolean,
        val presetId: String? = null,
    ) : VoiceAction

    data class SelectModel(
        val name: String,
    ) : Local

    data class SelectDelegation(
        val mode: String?,
    ) : Local

    data class SelectVoice(
        val name: String,
    ) : Local

    data class InstructionsChanged(
        val value: String,
    ) : Local

    data class ConversationChanged(
        val value: String,
    ) : Local

    data class TargetLanguageChanged(
        val value: String,
    ) : Local

    data class NoiseReductionChanged(
        val enabled: Boolean,
    ) : Local

    data class PlayTranslationChanged(
        val enabled: Boolean,
    ) : Local

    data object ClearTranslation : VoiceAction

    data object ClearError : VoiceAction

    data object ExportHandled : VoiceAction

    data class Start(
        val mode: VoiceSessionMode,
        val supportsSubagents: Boolean = false,
    ) : Session

    data class SetMuted(
        val muted: Boolean,
    ) : Session

    data class SetOutputMuted(
        val muted: Boolean,
    ) : Session

    data class SetRecording(
        val enabled: Boolean,
    ) : Session

    data class SendText(
        val text: String,
    ) : Session

    data object Stop : Session

    data object LeaveScreen : Session

    data object ExportTranslation : Session

    data object Refresh : VoiceAction
}

@HiltViewModel
class VoiceViewModel
    @Suppress("LongParameterList") // Keep session capabilities and the chat and review repositories independently injectable.
    @Inject
    constructor(
        private val repository: RealtimeRepository,
        private val settings: SettingsRepository,
        private val sessions: VoiceSessions,
        private val voiceRepository: VoiceRepository? = null,
        private val review: VoiceCallReview? = null,
        private val conversations: ConversationRepository? = null,
        private val teams: AgentTeamRepository? = null,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(VoiceUiState())
        val state = mutableState.asStateFlow()
        val sessionState = sessions.state
        val reviewState = review?.state ?: MutableStateFlow(VoiceReviewState()).asStateFlow()
        private var persistedSettings = AppSettings()
        private var starting: Job? = null

        init {
            refresh()
            review?.bind(viewModelScope, sessionState)
        }

        fun onVoiceControl(action: VoiceControlAction) {
            viewModelScope.launch { runCatching { sessions.control(action) } }
        }

        fun onReviewAction(action: VoiceReviewAction) {
            review?.act(viewModelScope, action)
        }

        fun onAction(action: VoiceAction) {
            when (action) {
                is VoiceAction.SelectProvider -> selectProvider(action.name)
                is VoiceAction.SelectTeam -> mutableState.update { it.chooseTeam(action) }
                is VoiceAction.Local -> handleLocal(action)
                is VoiceAction.Session -> handleSession(action)
                VoiceAction.ClearError -> mutableState.update { it.copy(error = null) }
                VoiceAction.ClearTranslation -> mutableState.update { it.copy(completedTranslation = null) }
                VoiceAction.ExportHandled -> mutableState.update { it.copy(export = null) }
                VoiceAction.Refresh -> refresh()
            }
        }

        private fun handleLocal(action: VoiceAction.Local) {
            when (action) {
                is VoiceAction.SelectModel ->
                    mutableState.update { it.withModel(action.name) }
                is VoiceAction.SelectDelegation -> mutableState.update { it.copy(delegationMode = action.mode) }
                is VoiceAction.SelectVoice -> mutableState.update { it.copy(selectedVoice = action.name) }
                is VoiceAction.InstructionsChanged -> mutableState.update { it.copy(instructions = action.value) }
                is VoiceAction.ConversationChanged -> mutableState.update { it.copy(conversationId = action.value) }
                is VoiceAction.TargetLanguageChanged -> mutableState.update { it.copy(targetLanguage = action.value) }
                is VoiceAction.NoiseReductionChanged -> mutableState.update { it.copy(noiseReductionEnabled = action.enabled) }
                is VoiceAction.PlayTranslationChanged -> mutableState.update { it.copy(playTranslatedAudio = action.enabled) }
            }
        }

        private fun handleSession(action: VoiceAction.Session) {
            when (action) {
                is VoiceAction.Start -> start(action.mode, action.supportsSubagents)
                is VoiceAction.SetMuted -> sessions.setMuted(action.muted)
                is VoiceAction.SetOutputMuted -> sessions.setOutputMuted(action.muted)
                is VoiceAction.SetRecording -> sessions.setRecording(action.enabled)
                is VoiceAction.SendText -> onVoiceControl(VoiceControlAction.Text(action.text))
                VoiceAction.Stop -> stopSession()
                VoiceAction.LeaveScreen -> leaveScreen()
                VoiceAction.ExportTranslation -> exportTranslation()
            }
        }

        private fun leaveScreen() {
            starting?.cancel()
            if (sessions.navigation?.retain(sessions.state.value) != true) stopSession()
        }

        private fun stopSession() {
            starting?.cancel()
            val session = sessions.state.value
            if (session.mode == VoiceSessionMode.Translation) {
                val text = TranslationText(session.sourceTranscript, session.translatedTranscript)
                if (text.hasText) mutableState.update { it.copy(completedTranslation = text) }
            }
            sessions.stop()
        }

        private fun refresh() {
            viewModelScope.launch {
                mutableState.update { it.copy(loading = true, error = null) }
                runCatching {
                    coroutineScope {
                        val settings = async { settings.settings.first() }
                        val models = async { voiceRepository?.models() }
                        val providers = optionalProviders { models.await() }
                        Triple(providers, settings.await(), models.await())
                    }
                }.onSuccess { (providers, saved, models) -> applyLoaded(providers, saved, models) }
                    .onFailure { error -> mutableState.update { it.copy(loading = false, error = error.message) } }
            }
        }

        private suspend fun optionalProviders(models: suspend () -> List<VoiceModel>?): List<RealtimeProvider> =
            runCatching { repository.providers() }.getOrElse { failure ->
                if (failure !is Exception || failure is CancellationException) throw failure
                // Legacy defaults and translation support are optional when the call catalog can stand alone.
                if (models().orEmpty().none { it.configured && it.compatible }) throw failure
                emptyList()
            }

        private fun applyLoaded(
            providers: List<RealtimeProvider>,
            saved: AppSettings,
            catalog: List<VoiceModel>?,
        ) {
            persistedSettings = saved
            val models = (catalog ?: providers.flatMap { it.voiceModels() }).filter { it.configured && it.compatible }
            val name = initialVoiceProvider(models, providers, saved.realtimeProvider)
            mutableState.value =
                VoiceUiState(
                    providers = providers,
                    models = models,
                    completedTranslation = mutableState.value.completedTranslation,
                    instructions = saved.instructions,
                    loading = false,
                ).withProvider(name, saved)
            if (models.any { it.isLive }) discoverTeams()
        }

        private fun discoverTeams() {
            viewModelScope.launch {
                val supported =
                    runCatching { teams?.catalog() }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                mutableState.update { it.copy(teamCatalog = supported) }
            }
        }

        private fun selectProvider(name: String) {
            mutableState.update { state ->
                if (state.selectedProvider == name) state else state.withProvider(name, persistedSettings)
            }
        }

        private fun start(
            mode: VoiceSessionMode,
            supportsSubagents: Boolean,
        ) {
            val state = mutableState.value
            val invalid = state.startError(mode)
            starting?.cancel()

            if (invalid != null) {
                mutableState.update { it.copy(error = invalid) }
                return
            }

            val sessionProvider = if (mode == VoiceSessionMode.Translation) TRANSLATION_PROVIDER else state.selectedProvider
            mutableState.update { it.copy(completedTranslation = null) }
            persistSelection(state)
            val configuration = state.toConfiguration(mode, sessionProvider)
            val selection = persistedSettings.selectedToolFunctions.filterNot(PresentationTool::reserved)
            starting =
                viewModelScope.launch {
                    val policy =
                        if (selection == selection.allowedChatTools(null) ||
                            mode == VoiceSessionMode.Translation
                        ) {
                            null
                        } else {
                            resolveFresh(configuration.conversationId)
                        }
                    ensureActive()
                    if (mutableState.value.conversationId != state.conversationId) return@launch
                    sessions.start(
                        configuration.copy(
                            toolNames = selection.voiceTools(policy),
                            supportsAgentTeams = state.newTeamCall(mode),
                            teamPresetId = state.teamPresetId.takeIf { state.newTeamCall(mode) },
                            supportsSubagents =
                                mode != VoiceSessionMode.Translation && supportsSubagents && review?.supportsSubagents == true,
                        ),
                    )
                }
        }

        private suspend fun resolveFresh(id: String?): Boolean? =
            withTimeoutOrNull(2_000L) {
                runCatching {
                    if (id == null) conversations?.chatDefaults()?.fresh else conversations?.conversation(id)?.takeIf { it.id == id }?.fresh
                }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            }

        private fun exportTranslation() {
            viewModelScope.launch {
                mutableState.update { it.copy(isExporting = true, error = null) }
                runCatching { sessions.exportTranslationAudio() }
                    .onSuccess { export -> mutableState.update { it.copy(isExporting = false, export = export) } }
                    .onFailure { error ->
                        mutableState.update {
                            it.copy(isExporting = false, error = error.message ?: "Translated audio could not be exported.")
                        }
                    }
            }
        }

        private fun persistSelection(state: VoiceUiState) {
            val legacy = state.model?.runtime != "live"
            persistedSettings =
                persistedSettings.copy(
                    instructions = state.instructions,
                    realtimeProvider = if (legacy) state.selectedProvider else persistedSettings.realtimeProvider,
                    realtimeModel = if (legacy) state.selectedModel else persistedSettings.realtimeModel,
                    realtimeVoice = if (legacy) state.selectedVoice else persistedSettings.realtimeVoice,
                )
            viewModelScope.launch { settings.update(persistedSettings) }
        }
    }

private fun initialVoiceProvider(
    models: List<VoiceModel>,
    providers: List<RealtimeProvider>,
    saved: String,
): String {
    val available = models.map { it.provider }.toSet()
    return saved.takeIf { it in available }
        ?: providers.firstOrNull { it.enabled && it.name in available }?.name
        ?: models.firstOrNull()?.provider
        ?: providers.firstOrNull { it.enabled }?.name.orEmpty()
}

private fun VoiceUiState.toConfiguration(
    mode: VoiceSessionMode,
    provider: String,
) = VoiceSessionConfiguration(
    provider = provider,
    mode = mode,
    conversationId = conversationId.trim().takeIf(String::isNotEmpty),
    model = selectedModel.trim().takeIf(String::isNotEmpty).takeUnless { mode == VoiceSessionMode.Translation },
    voice = selectedVoice.trim().takeIf(String::isNotEmpty),
    instructions = instructions.trim().takeIf(String::isNotEmpty),
    targetLanguage = targetLanguage.trim(),
    noiseReductionEnabled = noiseReductionEnabled,
    playTranslatedAudio = playTranslatedAudio,
    catalogModelId = model?.id.takeIf { mode != VoiceSessionMode.Translation && model?.isLive == true },
    delegationMode = delegationMode.takeUnless { mode == VoiceSessionMode.Translation },
    runtime = model?.runtime.takeUnless { mode == VoiceSessionMode.Translation } ?: "realtime",
)

private fun VoiceUiState.withProvider(
    name: String,
    saved: AppSettings,
): VoiceUiState {
    val preferred = providers.firstOrNull { it.name == name }?.defaultModel
    val sameProvider = name == saved.realtimeProvider
    val selection =
        models.firstOrNull { sameProvider && it.provider == name && it.providerModel == saved.realtimeModel }
            ?: resolveVoiceModel(models, name, "", preferred)
    val voice = saved.realtimeVoice.takeIf { value -> sameProvider && selection?.voices?.any { it.id == value } == true }

    return copy(
        selectedProvider = name,
        selectedModel = selection?.providerModel.orEmpty(),
        selectedVoice = voice ?: selection?.defaultVoice.orEmpty(),
        delegationMode = null,
    )
}

private fun VoiceUiState.withModel(name: String): VoiceUiState {
    val selection = models.firstOrNull { it.provider == selectedProvider && it.providerModel == name }

    return copy(selectedModel = name, selectedVoice = selection?.defaultVoice ?: selectedVoice, delegationMode = null)
}

internal fun VoiceUiState.startError(mode: VoiceSessionMode): String? =
    when {
        mode == VoiceSessionMode.Translation -> translationError()
        selectedProvider.isBlank() -> "No realtime provider is available."
        model == null -> "Choose an available voice model."
        newTeamCall(mode) && !teams.permits(TeamChoice(teamPresetId)) -> "Choose an available team or turn off Agent Teams."
        mode == VoiceSessionMode.Inline && conversationId.isBlank() -> "Choose a conversation for an inline call."
        else -> null
    }

internal val VoiceUiState.hasTranslationProvider: Boolean
    get() = providers.any { it.enabled && it.name == TRANSLATION_PROVIDER }

private fun VoiceUiState.translationError(): String? =
    when {
        !hasTranslationProvider -> "OpenAI realtime translation is unavailable."
        targetLanguage.isBlank() -> "Choose a target language."
        else -> null
    }

private const val TRANSLATION_PROVIDER = "openai"

private fun VoiceUiState.newTeamCall(mode: VoiceSessionMode) = mode == VoiceSessionMode.Call && canChooseTeam && teamSelected

internal fun VoiceUiState.chooseTeam(action: VoiceAction.SelectTeam): VoiceUiState {
    if (!canChooseTeam) return this
    if (action.enabled && !teams.permits(TeamChoice(action.presetId))) return this
    return copy(teamSelected = action.enabled, teamPresetId = action.presetId.takeIf { action.enabled })
}
