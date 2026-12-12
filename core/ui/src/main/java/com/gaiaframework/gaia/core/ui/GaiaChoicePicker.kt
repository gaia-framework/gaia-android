package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** A compact selector opening a searchable, vertically scrolling catalog. */
@Composable
fun GaiaChoicePicker(
    label: String,
    selected: String,
    choices: List<GaiaChoice>,
    enabled: Boolean = true,
    onSelect: (String) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        OutlinedButton(
            onClick = {
                focus.clearFocus()
                open = true
            },
            enabled = enabled && choices.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().testTag("choice-picker-$label"),
        ) {
            val emptySelection = if (choices.isEmpty()) R.string.gaia_ui_no_options else R.string.gaia_ui_select_option
            val display = choices.firstOrNull { it.id == selected }?.title ?: selected.ifBlank { stringResource(emptySelection) }
            Text(display, Modifier.weight(1f))
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
        }
    }
    if (open && enabled) {
        ChoiceDialog(label, selected, choices, onDismiss = { open = false }) {
            open = false
            onSelect(it)
        }
    }
}

@Composable
private fun ChoiceDialog(
    label: String,
    selected: String,
    choices: List<GaiaChoice>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var appliedQuery by rememberSaveable { mutableStateOf("") }
    val selectedIndex = choices.indexOfFirst { it.id == selected }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex)
    val visible =
        choices.filter {
            it.title.contains(query.trim(), true) ||
                it.id.contains(query.trim(), true) ||
                it.detail.contains(query.trim(), true)
        }
    LaunchedEffect(query) {
        if (query != appliedQuery) {
            listState.scrollToItem(if (query.isBlank()) selectedIndex else 0)
            appliedQuery = query
        }
    }
    ExpandedEditorDialog(stringResource(R.string.gaia_ui_choose_value, label), onDismiss) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxHeight < 240.dp
            Column(Modifier.fillMaxSize().testTag("choice-dialog-$label")) {
                ChoiceSearchHeader(label, query, { query = it }, onDismiss, compact)
                HorizontalDivider()
                if (visible.isEmpty()) {
                    Text(stringResource(R.string.gaia_ui_no_matching_options), Modifier.padding(20.dp))
                }
                LazyColumn(Modifier.weight(1f).selectableGroup().testTag("choice-list-$label"), state = listState) {
                    items(visible, key = GaiaChoice::id) { choice ->
                        ChoiceRow(choice, choice.id == selected) { onSelect(choice.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceSearchHeader(
    label: String,
    query: String,
    onQuery: (String) -> Unit,
    onDismiss: () -> Unit,
    compact: Boolean,
) {
    Column(Modifier.padding(if (compact) 8.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!compact) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.gaia_ui_choose_value, label),
                    Modifier.weight(1f).semantics {
                        heading()
                    },
                    style = MaterialTheme.typography.titleLarge,
                )
                GaiaIconButton("Close $label picker", Icons.Outlined.Close, onDismiss)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                label = { Text(stringResource(R.string.gaia_ui_search_value, label)) },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        GaiaIconButton(
                            stringResource(R.string.gaia_ui_clear_search),
                            Icons.Outlined.Close,
                            { onQuery("") },
                        )
                    }
                },
                modifier = Modifier.weight(1f),
            )
            if (compact) GaiaIconButton("Close $label picker", Icons.Outlined.Close, onDismiss)
        }
    }
}

@Composable
private fun ChoiceRow(
    choice: GaiaChoice,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .testTag("choice-${choice.id}")
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(choice.title, style = MaterialTheme.typography.bodyLarge)
            if (choice.detail.isNotBlank()) {
                Text(choice.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        RadioButton(selected = selected, onClick = null)
    }
}
