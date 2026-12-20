package com.gaiaframework.gaia.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.model.InteractiveMode
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker

@Composable
fun NativeToolSettings(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    var showingPicker by rememberSaveable { mutableStateOf(false) }
    SettingsCard(stringResource(R.string.gaia_settings_tools), Icons.Outlined.Extension) {
        Text(
            stringResource(R.string.gaia_settings_tool_functions_description),
            style = MaterialTheme.typography.bodySmall,
        )
        if (state.imageCatalog.discoveryFailed) {
            Text(
                stringResource(R.string.gaia_settings_discovery_is_unavailable_saved_choices_are_preserved),
            )
        }
        OutlinedButton(onClick = { showingPicker = true }, enabled = !state.isSaving) {
            Text(stringResource(R.string.gaia_settings_choose_functions_value_selected, state.settings.selectedToolFunctions.size))
        }

        GaiaChoicePicker(
            label = "Interactive answers",
            selected = state.settings.interactiveMode.name,
            choices = InteractiveMode.entries.map { GaiaChoice(it.name, it.label) },
            enabled = !state.isSaving,
        ) { onAction(SettingsAction.Edit(state.settings.copy(interactiveMode = InteractiveMode.valueOf(it)))) }
        Text(
            when {
                !state.imageCatalog.offersInteractiveAnswers -> "This server is not offering interactive answers."
                state.settings.interactiveMode == InteractiveMode.OnRequest -> "Tap Interactive in chat for one reply."
                state.settings.interactiveMode == InteractiveMode.Automatic -> "Let the model choose controls and charts when useful."
                else -> "Existing interactive answers stay available."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Text("Applies to this sign-in. Interactive replies may need an extra model turn.", style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.gaia_settings_save_settings_below_to_apply_your_choices), style = MaterialTheme.typography.bodySmall)
    }
    if (showingPicker) {
        ToolFunctionPicker(state, onAction) { showingPicker = false }
    }
}
