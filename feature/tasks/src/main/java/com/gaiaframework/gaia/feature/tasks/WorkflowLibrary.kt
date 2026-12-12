package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp

@Composable
internal fun WorkflowLibrary(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = model::newDraft, enabled = !state.busy) { Text("New workflow") }
        if (state.hasLocalEdits) TextButton(onClick = model::resumeDraft) { Text("Resume edited draft") }
    }
    Text("Saved workflows", style = MaterialTheme.typography.titleMedium)
    WorkflowCatalogPicker(state, model)
}

@Composable
internal fun WorkflowFeedback(state: WorkflowsState) {
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.message.isNotBlank()) Text(state.message, color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun WorkflowSelectedPin(
    state: WorkflowsState,
    label: String,
) {
    Text(if (state.hasPublishedPin) label + " " + state.chosenVersion + "." else "Choose a published version to continue.")
}

@Composable
internal fun WorkflowDraftActions(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    val focus = LocalFocusManager.current
    Field("Workflow name", state.name, model::editName)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            onClick = {
                focus.clearFocus()
                model.save()
            },
            enabled = !state.busy && state.name.isNotBlank(),
        ) { Text("Save draft") }
        Button(
            onClick = {
                focus.clearFocus()
                model.publish()
            },
            enabled = !state.busy && state.name.isNotBlank(),
        ) {
            Text(if (state.selected?.publishedVersion == null) "Publish first version" else "Publish new version")
        }
    }
}
