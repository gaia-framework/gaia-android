package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.DelegationCapabilities

@Composable
internal fun ReleaseComposer(
    draft: Draft,
    policy: DelegationCapabilities,
    enabled: Boolean,
    edit: (Draft) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val available = enabled && draft.steps.size < policy.maxSteps
    TextButton({ open = true }, enabled = available) { Text("Add release step") }
    if (!open) return
    val options = policy.releaseSteps(draft.permission)
    var kind by remember { mutableStateOf("") }
    val selected = options.firstOrNull { it.kind == kind }
    if (selected == null) {
        StepPicker(options, { open = false }, { kind = it })
    } else {
        StepEditor(selected, draft.steps, available, { kind = "" }) { label ->
            open = false
            edit(draft.copy(checks = (draft.steps + label).joinToString("\n")))
        }
    }
}

@Composable
private fun StepPicker(
    options: List<ReleaseStep>,
    close: () -> Unit,
    select: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Add release step") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.groupBy { it.kind in releaseVerbs }.forEach { (writes, group) ->
                    SectionTitle(if (writes) "Repository changes" else "Read-only checks")
                    group.forEach { step ->
                        TextButton({ select(step.kind) }) { Text(step.title) }
                    }
                }
                Supporting("Add steps for each repository. GAIA checks the plan before you can approve it.")
            }
        },
        confirmButton = { TextButton(close) { Text("Cancel") } },
    )
}

@Composable
private fun StepEditor(
    step: ReleaseStep,
    previous: List<String>,
    enabled: Boolean,
    back: () -> Unit,
    add: (String) -> Unit,
) {
    var values by remember { mutableStateOf(mapOf(ReleaseField.Distribution to "latest")) }
    val error = step.error(values, previous)
    AlertDialog(
        onDismissRequest = back,
        title = { Text(step.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Supporting("Step ${previous.size + 1} · References like @1 use an earlier verified result in this repository.")
                step.inputs.sortedBy { it == ReleaseField.Release }.forEach { field ->
                    StepField(field, values, previous) { values = values + (field to it) }
                }
                if (error == null) {
                    Text(step.line(values), style = MaterialTheme.typography.bodySmall)
                } else if (step.inputs.all { !values[it].isNullOrBlank() }) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { Button({ add(step.line(values)) }, enabled = enabled && error == null) { Text("Add step") } },
        dismissButton = { TextButton(back) { Text("Back") } },
    )
}

@Composable
private fun StepField(
    field: ReleaseField,
    values: Map<ReleaseField, String>,
    previous: List<String>,
    edit: (String) -> Unit,
) {
    OutlinedTextField(
        values[field].orEmpty(),
        onValueChange = edit,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(field.label) },
        placeholder = { Text(field.hint) },
    )
    FlowRow {
        field.references(previous, values).forEach { token ->
            TextButton({ edit(token) }) { Text("Use step ${token.drop(1)}") }
        }
    }
}
