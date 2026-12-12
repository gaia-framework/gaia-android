package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.Watcher

@Composable
internal fun LibrarySearch(
    label: String,
    query: String,
    change: (String) -> Unit,
    enabled: Boolean = true,
    submit: (() -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    val search = {
        focus.clearFocus()
        if (enabled) submit?.invoke()
        Unit
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = change,
            enabled = enabled,
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier.weight(1f),
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { change("") }, enabled = enabled) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear search")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
        )
        if (submit != null) TextButton(onClick = search, enabled = enabled) { Text("Search") }
    }
}

@Composable
internal fun LibraryStatus(
    label: String,
    error: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (error) colors.errorContainer else colors.secondaryContainer,
        contentColor = if (error) colors.onErrorContainer else colors.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}

@Composable
internal fun LibraryDisclosure(
    label: String,
    expanded: Boolean,
    toggle: () -> Unit,
) {
    Surface(
        onClick = toggle,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
    ) {
        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
        }
    }
}

private val watcherStatuses = listOf("", "active", "paused", "completed", "needs_attention")

internal fun watcherStatusLabel(status: String): String =
    status.replace('_', ' ').replaceFirstChar(Char::uppercase).ifEmpty { "All statuses" }

internal fun List<Watcher>.matchingWatchers(
    query: String,
    status: String,
): List<Watcher> {
    val term = query.trim()
    return filter {
        (status.isEmpty() || it.status == status) &&
            (term.isEmpty() || it.name.contains(term, true) || it.instruction.contains(term, true) || it.source.contains(term, true))
    }
}

@Composable
internal fun WatcherStatusMenu(
    selected: String,
    change: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) {
            Text(watcherStatusLabel(selected))
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            watcherStatuses.forEach { status ->
                DropdownMenuItem(
                    text = { Text(watcherStatusLabel(status)) },
                    onClick = {
                        change(status)
                        expanded = false
                    },
                )
            }
        }
    }
}
