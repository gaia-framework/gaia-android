package com.gaiaframework.gaia.feature.assistants

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.gaia.core.model.ToolFunction
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
internal fun AssistantToolChoices(
    draft: AssistantDraft,
    state: AssistantsUiState,
    onAction: (AssistantsAction) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    var manual by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(enabled = !state.busy, onClick = {
        focus.clearFocus()
        open = true
    }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.gaia_assistants_choose_tools_value_selected, draft.toolIds().size))
    }
    TextButton(enabled = !state.busy, onClick = { manual = !manual }) {
        Text(
            if (manual) stringResource(R.string.gaia_assistants_hide_tool_ids) else stringResource(R.string.gaia_assistants_enter_tool_ids),
        )
    }
    if (manual) {
        Text(stringResource(R.string.gaia_assistants_separate_multiple_ids_with_commas), style = MaterialTheme.typography.bodySmall)
        DraftField("Tool IDs", draft.tools, enabled = !state.busy) { onAction(AssistantsAction.UpdateDraft(draft.copy(tools = it))) }
    }
    if (open && !state.busy) {
        AssistantToolDialog(draft.toolIds(), state.catalog.tools, { open = false }) { ids ->
            onAction(AssistantsAction.UpdateDraft(draft.copy(tools = ids.joinToString(", "))))
        }
    }
}

@Composable
private fun AssistantToolDialog(
    selected: List<String>,
    catalog: List<ToolFunction>,
    close: () -> Unit,
    onSelect: (List<String>) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val tools =
        (catalog + selected.filter { id -> catalog.none { it.name == id } }.map { ToolFunction(it, "Custom tool ID", "Custom") })
            .distinctBy { it.name }
            .filter { "${it.name} ${it.description} ${it.group}".contains(query.trim(), ignoreCase = true) }
            .sortedBy { it.name }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier
                .padding(16.dp)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .imePadding(),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.semantics { paneTitle = "Choose tools" }) {
                ToolSearch(query, { query = it }, close)
                HorizontalDivider()
                if (tools.isEmpty()) Text(stringResource(R.string.gaia_assistants_no_matching_tools), Modifier.padding(16.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(tools, key = ToolFunction::name) { tool ->
                        AssistantToolRow(tool, tool.name in selected) { checked ->
                            onSelect(if (checked) selected + tool.name else selected - tool.name)
                        }
                    }
                }
                Text(
                    stringResource(R.string.gaia_assistants_choices_apply_when_you_create_the_assistant),
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun ToolSearch(
    query: String,
    onQuery: (String) -> Unit,
    close: () -> Unit,
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.gaia_assistants_tools),
                Modifier.weight(1f).semantics {
                    heading()
                },
                style = MaterialTheme.typography.titleLarge,
            )
            GaiaIconButton(stringResource(R.string.gaia_assistants_close_tool_picker), Icons.Outlined.Close, close)
        }
        OutlinedTextField(query, onQuery, label = {
            Text(stringResource(R.string.gaia_assistants_search_tools))
        }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun AssistantToolRow(
    tool: ToolFunction,
    selected: Boolean,
    toggle: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(selected, role = Role.Checkbox, onValueChange = toggle)
            .testTag("assistant-tool-${tool.name}")
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(selected, onCheckedChange = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tool.name.replace('_', ' '), style = MaterialTheme.typography.bodyLarge)
            Text(tool.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(tool.description, style = MaterialTheme.typography.bodySmall)
        }
    }
}
