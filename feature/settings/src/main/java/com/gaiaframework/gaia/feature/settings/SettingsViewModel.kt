package com.gaiaframework.gaia.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.features.SystemStatusRepository
import com.gaiaframework.gaia.core.domain.features.UnavailableImageCatalog
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationState
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationStatus
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.SystemStatus
import com.gaiaframework.gaia.core.ui.NavigationRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val apiBaseUrl: String = "",
    val environment: String = "",
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val isCheckingStatus: Boolean = false,
    val systemStatus: SystemStatus? = null,
    val statusError: String? = null,
    val pushRegistration: PushRegistrationState = PushRegistrationState(),
    val message: String? = null,
    val imageCatalog: ImageCatalog = ImageCatalog(discoveryFailed = true),
    val voiceCatalog: SettingsVoiceCatalog = SettingsVoiceCatalog(),
    val modelCatalogLoading: Boolean = true,
    val savedSettings: AppSettings = settings,
    val saveError: String? = null,
    val saveCompletion: Int = 0,
    val pendingNavigation: NavigationRequest? = null,
    val awaitingSaveCompletion: Int? = null,
) {
    val hasUnsavedChanges: Boolean get() = !isLoading && settings != savedSettings
    val canSave: Boolean
        get() = !isLoading && !isSaving && (hasUnsavedChanges || pushRegistration.status == PushRegistrationStatus.ERROR)
    val navigationReady: Boolean
        get() =
            pendingNavigation != null &&
                awaitingSaveCompletion?.let { saveCompletion > it } == true &&
                !isSaving &&
                !hasUnsavedChanges &&
                saveError == null
}

sealed interface SettingsAction {
    data class Edit(
        val settings: AppSettings,
    ) : SettingsAction

    data object Save : SettingsAction

    data object Discard : SettingsAction

    data class LeaveRequested(
        val request: NavigationRequest,
    ) : SettingsAction

    data object CancelLeaving : SettingsAction

    data object SaveAndLeave : SettingsAction

    data object CheckStatus : SettingsAction

    data object ReloadVoiceCatalog : SettingsAction

    data object ReloadModelCatalog : SettingsAction
}

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val repository: SettingsRepository,
        private val systemStatusRepository: SystemStatusRepository,
        private val pushRegistration: PushRegistrationCoordinator,
        configuration: EnvironmentConfiguration,
        private val voiceCatalogLoader: SettingsVoiceCatalogLoader,
        private val catalogRepository: ImageCatalogRepository = UnavailableImageCatalog,
    ) : ViewModel() {
        private val mutableState =
            MutableStateFlow(
                SettingsUiState(
                    apiBaseUrl = configuration.apiBaseUrl,
                    environment = configuration.name,
                ),
            )
        val state: StateFlow<SettingsUiState> = mutableState.asStateFlow()
        private var modelCatalogStarted = false

        init {
            viewModelScope.launch {
                repository.settings.collectLatest { settings ->
                    mutableState.update {
                        it.copy(
                            settings = if (it.hasUnsavedChanges || it.isSaving) it.settings else settings,
                            savedSettings = settings,
                            isLoading = false,
                        )
                    }
                }
            }
            viewModelScope.launch {
                pushRegistration.state.collectLatest { registration ->
                    mutableState.update { it.copy(pushRegistration = registration) }
                }
            }
            checkStatus()
            loadVoiceCatalog()
            loadModelCatalog()
        }

        private fun loadModelCatalog() {
            if (mutableState.value.modelCatalogLoading && modelCatalogStarted) return
            modelCatalogStarted = true
            viewModelScope.launch {
                mutableState.update { it.copy(modelCatalogLoading = true) }
                val catalog =
                    try {
                        catalogRepository.discover()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        ImageCatalog(discoveryFailed = true)
                    }
                mutableState.update { it.copy(imageCatalog = catalog, modelCatalogLoading = false) }
            }
        }

        fun onAction(action: SettingsAction) {
            when (action) {
                is SettingsAction.Edit -> edit(action.settings)
                SettingsAction.Save, SettingsAction.SaveAndLeave -> save(leaving = action == SettingsAction.SaveAndLeave)
                SettingsAction.Discard -> discard()
                is SettingsAction.LeaveRequested -> requestLeave(action.request)
                SettingsAction.CancelLeaving ->
                    mutableState.update { it.copy(pendingNavigation = null, awaitingSaveCompletion = null) }
                SettingsAction.CheckStatus -> checkStatus()
                SettingsAction.ReloadVoiceCatalog -> loadVoiceCatalog()
                SettingsAction.ReloadModelCatalog -> loadModelCatalog()
            }
        }

        private fun edit(settings: AppSettings) {
            if (!mutableState.value.isSaving) {
                mutableState.update { it.copy(settings = settings, message = null, saveError = null) }
            }
        }

        private fun discard() {
            if (!mutableState.value.isSaving) {
                mutableState.update {
                    it.copy(
                        settings = it.savedSettings,
                        message = null,
                        saveError = null,
                        pendingNavigation = null,
                        awaitingSaveCompletion = null,
                    )
                }
            }
        }

        private fun requestLeave(request: NavigationRequest) {
            mutableState.update {
                it.copy(pendingNavigation = request, awaitingSaveCompletion = if (it.isSaving) it.saveCompletion else null)
            }
        }

        private fun loadVoiceCatalog() {
            loadSpeechVoices()
            loadRealtimeVoices()
        }

        private fun loadSpeechVoices() {
            viewModelScope.launch {
                mutableState.update { it.copy(voiceCatalog = it.voiceCatalog.copy(speechLoading = true, speechFailed = false)) }
                try {
                    val voices = voiceCatalogLoader.speechVoices()
                    mutableState.update {
                        it.copy(voiceCatalog = it.voiceCatalog.copy(speechVoices = voices, speechLoading = false))
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    mutableState.update { it.copy(voiceCatalog = it.voiceCatalog.copy(speechLoading = false, speechFailed = true)) }
                }
            }
        }

        private fun loadRealtimeVoices() {
            viewModelScope.launch {
                mutableState.update { it.copy(voiceCatalog = it.voiceCatalog.copy(realtimeLoading = true, realtimeFailed = false)) }
                try {
                    val (providers, models) = voiceCatalogLoader.realtimeOptions()
                    mutableState.update {
                        it.copy(voiceCatalog = it.voiceCatalog.copy(providers = providers, models = models, realtimeLoading = false))
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    mutableState.update { it.copy(voiceCatalog = it.voiceCatalog.copy(realtimeLoading = false, realtimeFailed = true)) }
                }
            }
        }

        private fun save(leaving: Boolean = false) {
            if (mutableState.value.isSaving || mutableState.value.isLoading) return
            val snapshot = mutableState.value.settings
            mutableState.update {
                it.copy(
                    isSaving = true,
                    message = null,
                    saveError = null,
                    awaitingSaveCompletion = if (leaving) it.saveCompletion else it.awaitingSaveCompletion,
                )
            }
            viewModelScope.launch {
                runCatching { repository.update(snapshot) }
                    .onSuccess {
                        val pushSynchronized = runCatching { pushRegistration.sync() }.isSuccess
                        mutableState.update {
                            it.copy(
                                isSaving = false,
                                savedSettings = snapshot,
                                saveCompletion = it.saveCompletion + 1,
                                message =
                                    if (pushSynchronized) {
                                        "Settings saved on this device."
                                    } else {
                                        "Settings saved, but push registration needs attention."
                                    },
                            )
                        }
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        mutableState.update {
                            it.copy(
                                isSaving = false,
                                saveError = "Unable to save settings. Try again.",
                                saveCompletion = it.saveCompletion + 1,
                            )
                        }
                    }
            }
        }

        private fun checkStatus() {
            viewModelScope.launch {
                mutableState.update { it.copy(isCheckingStatus = true, statusError = null) }
                runCatching { systemStatusRepository.check() }
                    .onSuccess { status ->
                        mutableState.update { it.copy(isCheckingStatus = false, systemStatus = status) }
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        mutableState.update {
                            it.copy(
                                isCheckingStatus = false,
                                systemStatus = null,
                                statusError = "Unable to reach GAIA. Check your connection and try again.",
                            )
                        }
                    }
            }
        }
    }
