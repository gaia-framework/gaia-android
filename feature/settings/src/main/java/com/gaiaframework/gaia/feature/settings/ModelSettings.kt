package com.gaiaframework.gaia.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField

/** Catalog-backed defaults; choosing an option edits the Settings draft only. */
@Composable
fun ModelSettings(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val settings = state.settings
    val catalog = state.imageCatalog
    val models = catalog.chatModels.distinctBy { it.id }
    val enabled = !state.isSaving && !state.modelCatalogLoading && !catalog.discoveryFailed
    SettingsCard(stringResource(R.string.gaia_settings_model_and_instructions), Icons.Outlined.AutoAwesome) {
        GaiaChoicePicker(
            label = stringResource(R.string.gaia_settings_default_model),
            selected = settings.model,
            choices = models.map { GaiaChoice(it.id, it.name, it.id) },
            enabled = enabled,
        ) { onAction(SettingsAction.Edit(settings.copy(model = it))) }
        ModelCatalogStatus(state, onAction)
        ReasoningDefaults(state, enabled, onAction)
        Text(stringResource(R.string.gaia_settings_model_defaults_hint), style = MaterialTheme.typography.bodySmall)
        GaiaExpandableTextField(
            value = settings.instructions,
            onValueChange = { onAction(SettingsAction.Edit(settings.copy(instructions = it))) },
            label = stringResource(R.string.gaia_settings_default_instructions),
            enabled = !state.isSaving,
        )
    }
}

@Composable
private fun ModelCatalogStatus(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val catalog = state.imageCatalog
    when {
        state.modelCatalogLoading -> Text(stringResource(R.string.gaia_settings_loading_models))
        catalog.discoveryFailed -> {
            Text(stringResource(R.string.gaia_settings_models_failed))
            TextButton(onClick = { onAction(SettingsAction.ReloadModelCatalog) }, enabled = !state.isSaving) {
                Text(stringResource(R.string.gaia_settings_retry_models))
            }
        }
        catalog.chatModels.isEmpty() -> Text(stringResource(R.string.gaia_settings_models_empty))
        catalog.chatModels.none { it.id == state.settings.model } -> Text(stringResource(R.string.gaia_settings_model_unavailable))
    }
}

@Composable
private fun ReasoningDefaults(
    state: SettingsUiState,
    enabled: Boolean,
    onAction: (SettingsAction) -> Unit,
) {
    val settings = state.settings
    val efforts =
        state.imageCatalog.chatModels
            .firstOrNull { it.id == settings.model }
            ?.supportedReasoningEfforts
            .orEmpty()
            .distinct()
    if (efforts.isNotEmpty() && !state.imageCatalog.discoveryFailed) {
        val savedEffort = settings.reasoningEffortsByModel[settings.model]
        GaiaChoicePicker(
            label = stringResource(R.string.gaia_settings_reasoning_effort),
            selected = savedEffort?.takeIf { it in efforts }.orEmpty(),
            choices =
                listOf(GaiaChoice("", stringResource(R.string.gaia_settings_model_default))) +
                    efforts.map { GaiaChoice(it, it.replaceFirstChar(Char::titlecase)) },
            enabled = enabled,
        ) { effort ->
            val preferences = settings.reasoningEffortsByModel.toMutableMap()
            if (effort.isEmpty()) preferences.remove(settings.model) else preferences[settings.model] = effort
            onAction(SettingsAction.Edit(settings.copy(reasoningEffortsByModel = preferences)))
        }
        Text(stringResource(R.string.gaia_settings_reasoning_hint), style = MaterialTheme.typography.bodySmall)
        if (savedEffort != null && savedEffort !in efforts) {
            Text(stringResource(R.string.gaia_settings_effort_unavailable), style = MaterialTheme.typography.bodySmall)
        }
    }
}
