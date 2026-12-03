package com.gaiaframework.gaia.feature.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.MemoryEntry
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
fun MemoryScreen(viewModel: MemoryViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<MemoryConfirmation?>(null) }
    MemoryContent(
        state = state,
        onAction = viewModel::onAction,
        onConfirm = { confirm = it },
    )
    MemoryDialogs(
        state = state,
        confirmation = confirm,
        onAction = viewModel::onAction,
        onDismissConfirmation = { confirm = null },
    )
}

@Composable
private fun MemoryContent(
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
    onConfirm: (MemoryConfirmation) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { MemoryHeader(state, onAction, onClear = { onConfirm(MemoryConfirmation.ClearAll) }) }
        if (state.loading || state.busy) {
            item {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                )
            }
        }
        state.error?.let { message -> item { MemoryErrorState(message, onAction) } }
        if (!state.loading && state.items.isEmpty() && state.error == null) {
            item { MemoryEmptyState(state.query.isNotBlank()) }
        }
        items(state.items, key = MemoryEntry::id) { memory ->
            MemoryRow(
                memory,
                onEdit = { onAction(MemoryAction.Edit(memory)) },
                onDelete = { onConfirm(MemoryConfirmation.Delete(memory)) },
            )
        }
        if (state.nextCursor != null) {
            item {
                Button(
                    enabled = !state.loading,
                    onClick = { onAction(MemoryAction.LoadMore) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                ) { Text(stringResource(R.string.gaia_memory_load_more)) }
            }
        }
    }
}

@Composable
private fun MemoryDialogs(
    state: MemoryUiState,
    confirmation: MemoryConfirmation?,
    onAction: (MemoryAction) -> Unit,
    onDismissConfirmation: () -> Unit,
) {
    state.editing?.let { MemoryEditDialog(state, onAction) }
    confirmation?.let { value ->
        MemoryConfirmationDialog(
            value,
            onDismiss = onDismissConfirmation,
            onConfirm = {
                when (value) {
                    MemoryConfirmation.ClearAll -> onAction(MemoryAction.ClearAll)
                    is MemoryConfirmation.Delete -> onAction(MemoryAction.Delete(value.memory.id))
                }
                onDismissConfirmation()
            },
        )
    }
}

@Composable
private fun MemoryHeader(
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.gaia_memory_memory), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(R.string.gaia_memory_value_saved_memories, state.total),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.gaia_memory_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = state.query,
            onValueChange = { onAction(MemoryAction.SetQuery(it)) },
            label = { Text(stringResource(R.string.gaia_memory_search_memories)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GaiaIconButton(stringResource(R.string.gaia_memory_search_memories), Icons.Outlined.Search, { onAction(MemoryAction.Search) })
            GaiaIconButton(
                stringResource(R.string.gaia_memory_refresh_memories),
                Icons.Outlined.Refresh,
                { onAction(MemoryAction.Refresh) },
            )
            TextButton(
                enabled = state.items.isNotEmpty() && !state.busy,
                onClick = onClear,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(stringResource(R.string.gaia_memory_clear_all))
            }
        }
    }
}

@Composable
private fun MemoryErrorState(
    message: String,
    onAction: (MemoryAction) -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.gaia_memory_memory_could_not_be_loaded), style = MaterialTheme.typography.titleMedium)
            Text(message, color = MaterialTheme.colorScheme.error)
            Button(onClick = { onAction(MemoryAction.Refresh) }) { Text(stringResource(R.string.gaia_memory_try_again)) }
        }
    }
}

@Composable
private fun MemoryEmptyState(filtered: Boolean) {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (filtered) "No matching memories" else "No saved memories yet",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                if (filtered) {
                    "Try a different search phrase."
                } else {
                    "Memories GAIA saves for future conversations will appear here."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MemoryRow(
    memory: MemoryEntry,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(memory.content)
            memory.summary?.takeIf { it.isNotBlank() && it != memory.content }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            memory.updatedAt?.let {
                Text(
                    stringResource(R.string.gaia_memory_updated_value, it),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GaiaIconButton(stringResource(R.string.gaia_memory_edit_memory), Icons.Outlined.Edit, onEdit)
                GaiaIconButton(stringResource(R.string.gaia_memory_delete_memory), Icons.Outlined.DeleteOutline, onDelete)
            }
        }
    }
}

@Composable
private fun MemoryEditDialog(
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onAction(MemoryAction.CloseEdit) },
        title = { Text(stringResource(R.string.gaia_memory_edit_memory)) },
        text = {
            GaiaDialogContent {
                OutlinedTextField(
                    value = state.editText,
                    onValueChange = { onAction(MemoryAction.SetEditText(it)) },
                    label = { Text(stringResource(R.string.gaia_memory_memory)) },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onAction(MemoryAction.SaveEdit) }) { Text(stringResource(R.string.gaia_memory_save)) } },
        dismissButton = {
            TextButton(
                onClick = { onAction(MemoryAction.CloseEdit) },
            ) { Text(stringResource(R.string.gaia_memory_cancel)) }
        },
    )
}

@Composable
private fun MemoryConfirmationDialog(
    confirmation: MemoryConfirmation,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val all = confirmation == MemoryConfirmation.ClearAll
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (all) {
                    stringResource(
                        R.string.gaia_memory_clear_every_memory,
                    )
                } else {
                    stringResource(R.string.gaia_memory_delete_this_memory)
                },
            )
        },
        text = { Text(stringResource(R.string.gaia_memory_this_action_cannot_be_undone)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
            ) {
                Text(
                    if (all) stringResource(R.string.gaia_memory_clear_all) else stringResource(R.string.gaia_memory_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_memory_cancel)) } },
    )
}

private sealed interface MemoryConfirmation {
    data object ClearAll : MemoryConfirmation

    data class Delete(
        val memory: MemoryEntry,
    ) : MemoryConfirmation
}
