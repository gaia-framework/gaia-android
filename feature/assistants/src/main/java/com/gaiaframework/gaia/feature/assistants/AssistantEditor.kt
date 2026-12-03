package com.gaiaframework.gaia.feature.assistants

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField

@Composable
internal fun AssistantEditor(
    draft: AssistantDraft,
    state: AssistantsUiState,
    onAction: (AssistantsAction) -> Unit,
) {
    GaiaCard(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.gaia_assistants_create_assistant), style = MaterialTheme.typography.headlineSmall)
            DraftField("Name", draft.name, enabled = !state.busy) { onAction(AssistantsAction.UpdateDraft(draft.copy(name = it))) }
            GaiaExpandableTextField(
                draft.description,
                { onAction(AssistantsAction.UpdateDraft(draft.copy(description = it))) },
                label = stringResource(R.string.gaia_assistants_description),
                enabled = !state.busy,
            )
            AssistantCatalogStatus(state, onAction)
            AssistantModelChoice(draft, state, onAction)
            GaiaExpandableTextField(
                draft.instructions,
                { onAction(AssistantsAction.UpdateDraft(draft.copy(instructions = it))) },
                label = stringResource(R.string.gaia_assistants_instructions),
                enabled = !state.busy,
            )
            AssistantToolChoices(draft, state, onAction)
            AssistantDelegationOption(draft.delegationEnabled, !state.busy) {
                onAction(AssistantsAction.UpdateDraft(draft.copy(delegationEnabled = it)))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    enabled = !state.busy,
                    onClick = { onAction(AssistantsAction.Save) },
                ) { Text(stringResource(R.string.gaia_assistants_create)) }
                TextButton(enabled = !state.busy, onClick = {
                    onAction(AssistantsAction.CloseDetail)
                }) { Text(stringResource(R.string.gaia_assistants_cancel)) }
            }
        }
    }
}

@Composable
private fun AssistantCatalogStatus(
    state: AssistantsUiState,
    onAction: (AssistantsAction) -> Unit,
) {
    if (state.catalogLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.catalog.discoveryFailed) {
        Text(
            stringResource(R.string.gaia_assistants_catalog_unavailable_description),
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(enabled = !state.catalogLoading && !state.busy, onClick = { onAction(AssistantsAction.RetryCatalog) }) {
            Text(stringResource(R.string.gaia_assistants_retry_choices))
        }
    }
}

@Composable
private fun AssistantModelChoice(
    draft: AssistantDraft,
    state: AssistantsUiState,
    onAction: (AssistantsAction) -> Unit,
) {
    var manual by rememberSaveable { mutableStateOf(false) }
    if (manual) {
        DraftField("Model ID", draft.model, enabled = !state.busy) { onAction(AssistantsAction.UpdateDraft(draft.copy(model = it))) }
    } else {
        GaiaChoicePicker(
            "Model",
            draft.model,
            state.catalog.chatModels.map { GaiaChoice(it.id, it.name, it.id) },
            enabled = !state.busy,
        ) { onAction(AssistantsAction.UpdateDraft(draft.copy(model = it))) }
    }
    TextButton(enabled = !state.busy, onClick = { manual = !manual }) {
        Text(
            if (manual) stringResource(R.string.gaia_assistants_browse_models) else stringResource(R.string.gaia_assistants_enter_model_id),
        )
    }
}

@Composable
internal fun DraftField(
    label: String,
    value: String,
    enabled: Boolean = true,
    onValue: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
}
