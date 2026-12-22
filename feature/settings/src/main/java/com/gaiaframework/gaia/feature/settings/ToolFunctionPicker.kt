package com.gaiaframework.gaia.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.ToolFunction
import com.gaiaframework.gaia.core.ui.ExpandedEditorDialog
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
internal fun ToolFunctionPicker(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
    initialQuery: String = "",
    close: () -> Unit,
) {
    var editedQuery by rememberSaveable(initialQuery) { mutableStateOf<String?>(null) }
    val query = toolQueryText(editedQuery, initialQuery)
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    var expandedGroups by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val filtering = query.isNotBlank() || selectedOnly
    val selected = state.settings.selectedToolFunctions
    val groups = toolFunctionGroups(state.imageCatalog.tools, selected, editedQuery, selectedOnly, initialQuery)
    val unavailable = unavailableToolFunctions(state.imageCatalog.tools, selected, editedQuery, initialQuery)

    fun toggle(name: String) {
        onAction(
            SettingsAction.Edit(
                state.settings.copy(selectedToolFunctions = if (name in selected) selected - name else selected + name),
            ),
        )
    }

    ExpandedEditorDialog(stringResource(R.string.gaia_settings_tool_functions), close, Modifier.testTag("tool-function-picker")) {
        ToolPickerTitle(close)
        LazyColumn(Modifier.weight(1f).testTag("tool-function-list")) {
            // Keep the text field at one composition location when the IME changes the available height.
            item(key = "filters") {
                ToolPickerHeader(query, { editedQuery = it }, selectedOnly, { selectedOnly = it }, selected.distinct().size)
                HorizontalDivider()
            }
            item(key = "notice") { ToolPickerNotice(state.imageCatalog.discoveryFailed) }
            groups.forEach { group ->
                val expanded = group.id in expandedGroups || filtering
                item(key = "group:${group.id}") {
                    ToolGroupHeading(group, expanded, !filtering) {
                        expandedGroups = if (group.id in expandedGroups) expandedGroups - group.id else expandedGroups + group.id
                    }
                }
                if (expanded) {
                    items(group.functions, key = { "function:${it.name}" }) { tool ->
                        ToolFunctionRow(tool, tool.name in selected, !state.isSaving) { toggle(tool.name) }
                    }
                }
            }
            unavailableFunctions(unavailable, !state.isSaving, ::toggle)
            emptyFunctions(groups.isEmpty() && unavailable.isEmpty())
        }
    }
}

private fun LazyListScope.emptyFunctions(empty: Boolean) {
    if (empty) {
        item(key = "empty") {
            Text(stringResource(R.string.gaia_settings_no_matching_functions_are_available), Modifier.padding(16.dp))
        }
    }
}

private fun LazyListScope.unavailableFunctions(
    functions: List<String>,
    enabled: Boolean,
    toggle: (String) -> Unit,
) {
    if (functions.isNotEmpty()) {
        item(key = "unavailable-heading") { UnavailableFunctionsHeading() }
        items(functions, key = { "unavailable:$it" }) { name ->
            ToolFunctionSelection(name, toolLabel(name), true, enabled) { toggle(name) }
        }
    }
}

@Composable
private fun ToolPickerTitle(close: () -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.gaia_settings_tool_functions), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = close) { Text(stringResource(R.string.gaia_settings_done)) }
    }
}

@Composable
private fun ToolPickerNotice(discoveryFailed: Boolean) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (discoveryFailed) {
            Text(
                stringResource(R.string.gaia_settings_discovery_is_unavailable_saved_choices_are_preserved),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(stringResource(R.string.gaia_settings_tool_picker_save_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun UnavailableFunctionsHeading() {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.gaia_settings_unavailable_functions),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
        )
        Text(stringResource(R.string.gaia_settings_unavailable_functions_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ToolPickerHeader(
    query: String,
    onQuery: (String) -> Unit,
    selectedOnly: Boolean,
    onSelectedOnly: (Boolean) -> Unit,
    count: Int,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            label = { Text(stringResource(R.string.gaia_settings_search_tools_functions)) },
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    GaiaIconButton(stringResource(R.string.gaia_settings_clear_tool_search), Icons.Outlined.Close, { onQuery("") })
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("tool-function-search"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !selectedOnly, onClick = {
                onSelectedOnly(false)
            }, label = { Text(stringResource(R.string.gaia_settings_all_tools)) })
            FilterChip(
                selected = selectedOnly,
                onClick = { onSelectedOnly(true) },
                label = { Text(stringResource(R.string.gaia_settings_selected_tools, count)) },
            )
        }
    }
}

@Composable
private fun ToolGroupHeading(
    group: ToolFunctionGroup,
    expanded: Boolean,
    collapsible: Boolean,
    toggle: () -> Unit,
) {
    val state = stringResource(if (expanded) R.string.gaia_settings_group_expanded else R.string.gaia_settings_group_collapsed)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = collapsible, role = Role.Button, onClick = toggle)
            .testTag("tool-group-${group.id}")
            .semantics {
                heading()
                stateDescription = state
            }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                toolGroupLabel(group.id).ifBlank { stringResource(R.string.gaia_settings_other_tools) },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.gaia_settings_group_selection_count, group.selectedCount, group.totalCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (collapsible) Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
    }
    HorizontalDivider()
}

@Composable
private fun ToolFunctionRow(
    tool: ToolFunction,
    selected: Boolean,
    enabled: Boolean,
    toggle: () -> Unit,
) {
    var details by rememberSaveable(tool.name) { mutableStateOf(false) }
    var truncated by remember(tool.description) { mutableStateOf(false) }
    Column(Modifier.padding(bottom = 8.dp)) {
        ToolFunctionSelection(tool.name, toolLabel(tool.name), selected, enabled, toggle)
        if (tool.description.isNotBlank()) {
            Text(
                tool.description,
                Modifier.padding(start = 52.dp, end = 16.dp),
                maxLines = if (details) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!details) truncated = it.hasVisualOverflow },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (details || truncated) {
                TextButton(
                    onClick = { details = !details },
                    modifier = Modifier.padding(start = 40.dp).testTag("tool-details-${tool.name}"),
                ) {
                    Text(stringResource(if (details) R.string.gaia_settings_less_tool_detail else R.string.gaia_settings_more_tool_detail))
                }
            }
        }
    }
}

@Composable
private fun ToolFunctionSelection(
    name: String,
    title: String,
    selected: Boolean,
    enabled: Boolean,
    toggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = { toggle() })
            .testTag("tool-function-$name")
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked = selected, onCheckedChange = null, enabled = enabled, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (name != title) Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
