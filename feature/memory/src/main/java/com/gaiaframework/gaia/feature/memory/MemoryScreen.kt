package com.gaiaframework.gaia.feature.memory

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.MemoryEntry
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun MemoryScreen(
    viewModel: MemoryViewModel = hiltViewModel(),
    onOpenIdentity: (() -> Unit)? = null,
    onOpenSource: ((String, String) -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<MemoryConfirmation?>(null) }
    MemoryContent(
        state = state,
        onAction = viewModel::onAction,
        onConfirm = { confirm = it },
        onOpenIdentity = onOpenIdentity,
        onOpenSource = onOpenSource,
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
    onOpenIdentity: (() -> Unit)?,
    onOpenSource: ((String, String) -> Unit)?,
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
    onConfirm: (MemoryConfirmation) -> Unit,
) {
    var reviewing by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
                    Text(
                        stringResource(R.string.gaia_memory_memory),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        stringResource(R.string.gaia_memory_description),
                        modifier = Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                MemoryPreferences(state, onAction, reviewing) { expanded ->
                    reviewing = expanded
                    if (expanded) onAction(MemoryAction.ReviewLearning)
                }
            }
            items(if (reviewing) state.learned else emptyList(), key = { "learned-" + it.id }) { item ->
                LearnedMemoryCard(item, state, onAction, onOpenSource) { onConfirm(MemoryConfirmation.Forget(item.id, item.quote)) }
            }
            if (reviewing && state.learnedCursor != null) {
                item {
                    TextButton(
                        onClick = { onAction(MemoryAction.OlderLearning) },
                        enabled = state.canManageLearning,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    ) { Text("Load older learned memories") }
                }
            }
            if (onOpenIdentity != null) {
                item { IdentityShortcut(onOpenIdentity) }
            }
            savedMemoryItems(state, onAction, onConfirm)
        }
    }
}

@Composable
private fun IdentityShortcut(onOpenIdentity: () -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
        Text("GAIA identity", modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text(
            "GAIA’s own experiences, reflections and preferences.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onOpenIdentity) { Text("View GAIA’s identity") }
    }
}

private fun LazyListScope.savedMemoryItems(
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
    onConfirm: (MemoryConfirmation) -> Unit,
) {
    item { SavedMemoryControls(state, onAction) }
    if (state.loading || state.busy) {
        item {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            )
        }
    }
    if (state.editing == null) state.error?.let { message -> item { MemoryErrorState(message, onAction) } }
    if (!state.loading && state.items.isEmpty() && state.error == null) {
        item { MemoryEmptyState(state.appliedQuery.isNotBlank()) }
    }
    items(state.items, key = MemoryEntry::id) { memory ->
        MemoryRow(
            memory,
            scope = state.scopeLabel(memory.projectId),
            enabled = state.canEditSaved,
            onEdit = { onAction(MemoryAction.Edit(memory)) },
            onDelete = { onConfirm(MemoryConfirmation.Delete(memory)) },
        )
    }
    if (state.nextCursor != null) {
        item {
            Button(
                enabled = state.canEditSaved,
                onClick = { onAction(MemoryAction.LoadMore) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            ) { Text(stringResource(R.string.gaia_memory_load_more)) }
        }
    }
    item {
        ClearMemoriesAction(state) { onConfirm(MemoryConfirmation.ClearAll) }
    }
}

@Composable
private fun ClearMemoriesAction(
    state: MemoryUiState,
    onClear: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        HorizontalDivider()
        TextButton(
            enabled = state.canEditSaved && !state.learningBusy,
            modifier = Modifier.fillMaxWidth(),
            onClick = onClear,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Text(stringResource(R.string.gaia_memory_clear_action))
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
                    is MemoryConfirmation.Forget -> onAction(MemoryAction.ForgetLearned(value.id))
                    MemoryConfirmation.ClearAll -> onAction(MemoryAction.ClearAll)
                    is MemoryConfirmation.Delete -> onAction(MemoryAction.Delete(value.memory.id))
                }
                onDismissConfirmation()
            },
        )
    }
}

@Composable
private fun memorySearchAction(
    results: FocusRequester,
    onAction: (MemoryAction) -> Unit,
): () -> Unit {
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    return {
        scope.launch {
            // Let pending text-field focus requests settle before dismissing the keyboard.
            withFrameNanos { }
            results.requestFocus()
            keyboard?.hide()
        }
        onAction(MemoryAction.Search)
    }
}

@Composable
private fun SavedMemoryControls(
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
) {
    val results = remember { FocusRequester() }
    val search = memorySearchAction(results, onAction)
    Column(
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HorizontalDivider(modifier = Modifier.padding(bottom = 4.dp))
        SavedMemoryHeader(state, results, onAction)
        OutlinedTextField(
            value = state.query,
            enabled = !state.busy,
            isError = state.queryTooLong,
            supportingText = if (state.queryTooLong) ({ Text("Search can contain up to $SEARCH_LIMIT characters.") }) else null,
            onValueChange = { onAction(MemoryAction.SetQuery(it)) },
            label = { Text(stringResource(R.string.gaia_memory_search_memories)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (!state.queryTooLong) search() }),
            leadingIcon = {
                GaiaIconButton(
                    stringResource(R.string.gaia_memory_search_memories),
                    Icons.Outlined.Search,
                    search,
                    enabled = !state.busy && !state.queryTooLong,
                )
            },
            trailingIcon =
                if (state.query.isNotEmpty() || state.appliedQuery.isNotEmpty()) {
                    {
                        GaiaIconButton(
                            stringResource(R.string.gaia_memory_clear_search),
                            Icons.Outlined.Close,
                            {
                                onAction(MemoryAction.SetQuery(""))
                                search()
                            },
                            enabled = !state.busy,
                        )
                    }
                } else {
                    null
                },
        )
        if (state.appliedQuery.isNotEmpty() && !state.loading) {
            Text(
                pluralStringResource(R.plurals.gaia_memory_match_count, state.total, state.total, state.appliedQuery),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SavedMemoryHeader(
    state: MemoryUiState,
    results: FocusRequester,
    onAction: (MemoryAction) -> Unit,
) {
    val title =
        if (state.appliedQuery.isBlank() && !state.loading && state.error == null) {
            pluralStringResource(R.plurals.gaia_memory_saved_count, state.total, state.total)
        } else {
            stringResource(R.string.gaia_memory_saved)
        }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            modifier =
                Modifier
                    .weight(1f)
                    .focusRequester(results)
                    .focusable()
                    .semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        GaiaIconButton(
            stringResource(R.string.gaia_memory_refresh_memories),
            Icons.Outlined.Refresh,
            { onAction(MemoryAction.Refresh) },
            enabled = state.canEditSaved,
        )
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
    scope: String,
    enabled: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(scope, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(memory.content, style = MaterialTheme.typography.bodyLarge)
            memory.summary?.takeIf { it.isNotBlank() && it != memory.content }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            memory.updatedAt?.let {
                Text(
                    stringResource(
                        R.string.gaia_memory_updated_value,
                        remember(it) {
                            runCatching {
                                DateTimeFormatter
                                    .ofLocalizedDateTime(
                                        FormatStyle.MEDIUM,
                                        FormatStyle.SHORT,
                                    ).withZone(ZoneId.systemDefault())
                                    .format(Instant.parse(it))
                            }.getOrDefault(it)
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GaiaIconButton(stringResource(R.string.gaia_memory_edit_memory), Icons.Outlined.Edit, onEdit, enabled = enabled)
                GaiaIconButton(
                    stringResource(R.string.gaia_memory_delete_memory),
                    Icons.Outlined.DeleteOutline,
                    onDelete,
                    enabled = enabled,
                )
            }
        }
    }
}

@Composable
private fun MemoryEditDialog(
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
) {
    val error = if (state.editTooLong) "A saved memory can contain up to $SAVED_MEMORY_LIMIT characters." else state.error
    AlertDialog(
        onDismissRequest = { if (!state.busy) onAction(MemoryAction.CloseEdit) },
        title = { Text(stringResource(R.string.gaia_memory_edit_memory)) },
        text = {
            GaiaDialogContent {
                OutlinedTextField(
                    value = state.editText,
                    enabled = !state.busy,
                    isError = error != null,
                    supportingText = error?.let { message -> { Text(message) } },
                    onValueChange = { onAction(MemoryAction.SetEditText(it)) },
                    label = { Text(stringResource(R.string.gaia_memory_memory)) },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.busy && !state.editTooLong && state.editText.isNotBlank(),
                onClick = { onAction(MemoryAction.SaveEdit) },
            ) { Text(stringResource(R.string.gaia_memory_save)) }
        },
        dismissButton = {
            TextButton(
                enabled = !state.busy,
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
                if (confirmation is MemoryConfirmation.Forget) {
                    "Forget this learned memory?"
                } else if (all) {
                    stringResource(
                        R.string.gaia_memory_clear_every_memory,
                    )
                } else {
                    stringResource(R.string.gaia_memory_delete_this_memory)
                },
            )
        },
        text = {
            GaiaDialogContent {
                when (confirmation) {
                    is MemoryConfirmation.Forget -> {
                        Text(confirmation.quote, maxLines = 5, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(R.string.gaia_memory_forget_warning))
                    }
                    is MemoryConfirmation.Delete -> {
                        Text(confirmation.memory.content, maxLines = 5, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(R.string.gaia_memory_this_action_cannot_be_undone))
                    }
                    MemoryConfirmation.ClearAll -> Text(stringResource(R.string.gaia_memory_clear_all_warning))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
            ) {
                Text(
                    if (confirmation is MemoryConfirmation.Forget) {
                        "Forget"
                    } else if (all) {
                        stringResource(R.string.gaia_memory_clear_all)
                    } else {
                        stringResource(R.string.gaia_memory_delete)
                    },
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_memory_cancel)) } },
    )
}

private sealed interface MemoryConfirmation {
    data class Forget(
        val id: String,
        val quote: String,
    ) : MemoryConfirmation

    data object ClearAll : MemoryConfirmation

    data class Delete(
        val memory: MemoryEntry,
    ) : MemoryConfirmation
}
