package com.gaiaframework.gaia.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker

@Composable
fun VoiceSettings(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val catalog = state.voiceCatalog
    SettingsCard(stringResource(R.string.gaia_settings_voice_and_realtime), Icons.Outlined.GraphicEq) {
        SpeechVoiceSetting(state, onAction)
        RealtimeVoiceSettings(state, onAction)
        if (catalog.speechLoading || catalog.realtimeLoading) {
            Text(stringResource(R.string.gaia_settings_loading_voice_options), style = MaterialTheme.typography.bodySmall)
        }
        if (catalog.speechFailed || catalog.realtimeFailed) {
            Text(stringResource(R.string.gaia_settings_voice_discovery_failed), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(
                onClick = { onAction(SettingsAction.ReloadVoiceCatalog) },
                enabled = !state.isSaving && !catalog.speechLoading && !catalog.realtimeLoading,
            ) { Text(stringResource(R.string.gaia_settings_retry_voice_options)) }
        }
    }
}

@Composable
private fun SpeechVoiceSetting(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val catalog = state.voiceCatalog
    val choices =
        catalog.speechVoices
            .map {
                // Chat playback stores provider:voiceName, not the catalog's opaque voice ID.
                GaiaChoice(
                    "${it.provider}:${it.name}",
                    "${it.name} · ${it.provider}",
                    listOfNotNull(it.language, it.description).joinToString(" · "),
                )
            }.distinctBy { it.id }
    GaiaChoicePicker(
        label = stringResource(R.string.gaia_settings_default_speech_voice),
        selected = state.settings.voice,
        choices = listOf(GaiaChoice("", stringResource(R.string.gaia_settings_not_selected))) + choices,
        enabled = !state.isSaving && !catalog.speechLoading && !catalog.speechFailed,
    ) { onAction(SettingsAction.Edit(state.settings.copy(voice = it))) }
    if (!catalog.speechLoading && !catalog.speechFailed) {
        UnavailableSelectionHint(state.settings.voice, choices.map { it.id })
    }
}

@Composable
private fun RealtimeVoiceSettings(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val catalog = state.voiceCatalog
    val settings = state.settings
    val enabled = !state.isSaving && !catalog.realtimeLoading && !catalog.realtimeFailed
    val providers = catalog.models.map { it.provider }.distinct()
    val models = catalog.modelsFor(settings.realtimeProvider)
    val model = catalog.selectedModel(settings)
    val defaultChoice = GaiaChoice("", stringResource(R.string.gaia_settings_provider_default))
    GaiaChoicePicker(
        label = stringResource(R.string.gaia_settings_realtime_provider),
        selected = settings.realtimeProvider,
        choices = providers.map { GaiaChoice(it, it.uppercase()) },
        enabled = enabled,
    ) {
        if (it != settings.realtimeProvider) {
            onAction(SettingsAction.Edit(settings.copy(realtimeProvider = it, realtimeModel = "", realtimeVoice = "")))
        }
    }
    GaiaChoicePicker(
        label = stringResource(R.string.gaia_settings_realtime_model),
        selected = settings.realtimeModel,
        choices = listOf(defaultChoice) + models.map { GaiaChoice(it.providerModel, it.displayName, it.providerModel) },
        enabled = enabled && models.isNotEmpty(),
    ) {
        if (it != settings.realtimeModel) {
            onAction(SettingsAction.Edit(settings.copy(realtimeModel = it, realtimeVoice = "")))
        }
    }
    GaiaChoicePicker(
        label = stringResource(R.string.gaia_settings_realtime_voice),
        selected = settings.realtimeVoice,
        choices = listOf(defaultChoice) + model?.voices.orEmpty().map { GaiaChoice(it.id, it.displayName, it.tone.orEmpty()) },
        enabled = enabled && model != null,
    ) { onAction(SettingsAction.Edit(settings.copy(realtimeVoice = it))) }
    if (!catalog.realtimeLoading && !catalog.realtimeFailed) {
        UnavailableSelectionHint(settings.realtimeProvider, providers)
        UnavailableSelectionHint(settings.realtimeModel, models.map { it.providerModel })
        UnavailableSelectionHint(settings.realtimeVoice, model?.voices.orEmpty().map { it.id })
    }
}

@Composable
private fun UnavailableSelectionHint(
    selected: String,
    available: List<String>,
) {
    if (selected.isNotBlank() && selected !in available) {
        Text(stringResource(R.string.gaia_settings_saved_voice_unavailable), style = MaterialTheme.typography.bodySmall)
    }
}
