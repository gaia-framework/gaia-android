package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.model.ScheduledTask
import com.gaiaframework.gaia.core.model.scheduledTaskTime
import kotlinx.coroutines.delay

@Composable
fun TasksScreen(
    onOpenRoute: (String) -> Unit,
    viewModel: TasksViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.refresh()
                delay(15_000)
            }
        }
    }
    TasksContent(state, viewModel::onAction, onOpenRoute)
}

@Composable
fun TasksContent(
    state: TasksUiState,
    onAction: (TasksAction) -> Unit,
    onOpenRoute: (String) -> Unit,
) {
    var confirmation by remember { mutableStateOf<TasksAction.Operate?>(null) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(Modifier.widthIn(max = 900.dp).fillMaxWidth().padding(top = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GaiaHeading("Scheduled tasks", Modifier.weight(1f))
                    IconButton(onClick = { onAction(TasksAction.Refresh) }) { Icon(Icons.Outlined.Refresh, "Refresh tasks") }
                }
                Text(
                    "Reminders and AI work, scheduled by you or GAIA.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { onAction(TasksAction.Edit()) }, modifier = Modifier.padding(vertical = 12.dp)) { Text("New task") }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TaskFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = state.filter == filter,
                            onClick = { onAction(TasksAction.Filter(filter)) },
                            label = { Text(filter.label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = state.search,
                    onValueChange = { onAction(TasksAction.Search(it)) },
                    label = { Text("Search tasks") },
                    shape = MaterialTheme.shapes.medium,
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TaskErrors(state)
            }
        }
        if (state.loading) item { CircularProgressIndicator() }
        if (!state.loading && state.loadError == null && state.visible.isEmpty()) {
            item {
                Text("No tasks in this view. Create a task or choose another filter.", modifier = Modifier.padding(24.dp))
            }
        }
        items(state.visible, key = { it.id }) { task ->
            TaskCard(task, state.busy, onAction) { confirmation = it }
        }
    }
    TaskOverlays(state, onAction, onOpenRoute)
    confirmation?.let { pending -> TaskConfirmation(pending, onAction) { confirmation = null } }
}

@Composable
private fun TaskErrors(state: TasksUiState) {
    listOfNotNull(state.loadError, state.error.takeIf { state.draft == null }).forEach {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun TaskOverlays(
    state: TasksUiState,
    onAction: (TasksAction) -> Unit,
    onOpenRoute: (String) -> Unit,
) {
    state.draft?.let { TaskEditor(state, onAction) }
    state.selected?.let { TaskDetails(state, onAction, onOpenRoute) }
}

@Composable
private fun TaskConfirmation(
    pending: TasksAction.Operate,
    onAction: (TasksAction) -> Unit,
    dismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (pending.operation == TaskOperation.DELETE) "Delete task?" else "Cancel task?") },
        text = {
            Text(
                "Future occurrences will stop. Existing conversation messages stay. " +
                    "An AI run already in progress may continue; manage it from its conversation.",
            )
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Keep task") } },
        confirmButton = {
            TextButton(onClick = {
                onAction(pending)
                dismiss()
            }) { Text("Confirm") }
        },
    )
}

@Composable
private fun TaskCard(
    task: ScheduledTask,
    busy: Boolean,
    onAction: (TasksAction) -> Unit,
    confirm: (TasksAction.Operate) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    GaiaCard(
        modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth(),
        onClick = { onAction(TasksAction.Details(task)) },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${if (task.executionMode == "run") "AI task" else "Reminder"} · ${task.status}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { menu = true }, enabled = !busy) { Icon(Icons.Outlined.MoreVert, "Task actions") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    TaskMenu(task, onAction, confirm) { menu = false }
                }
            }
            Text(task.text, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text("${task.recurrenceRule ?: "One time"} · ${task.timezone}", style = MaterialTheme.typography.bodySmall)
            if (task.status == "active") {
                Text("Next: ${scheduledTaskTime(task.nextTriggerAt, task.timezone)}", style = MaterialTheme.typography.bodySmall)
            }
            Text("Details & history", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun TaskMenu(
    task: ScheduledTask,
    onAction: (TasksAction) -> Unit,
    confirm: (TasksAction.Operate) -> Unit,
    dismiss: () -> Unit,
) {
    if (task.editable) {
        DropdownMenuItem(text = { Text("Edit") }, onClick = {
            dismiss()
            onAction(TasksAction.Edit(task))
        })
    }
    val operation =
        when (task.status) {
            "active" -> TaskOperation.PAUSE
            "paused" -> TaskOperation.RESUME
            else -> null
        }
    operation?.let {
        DropdownMenuItem(text = { Text(if (it == TaskOperation.PAUSE) "Pause" else "Resume") }, onClick = {
            dismiss()
            onAction(TasksAction.Operate(task, it))
        })
    }
    if (task.editable) {
        DropdownMenuItem(text = { Text("Cancel task") }, onClick = {
            dismiss()
            confirm(TasksAction.Operate(task, TaskOperation.CANCEL))
        })
    }
    DropdownMenuItem(text = { Text("Delete") }, onClick = {
        dismiss()
        confirm(TasksAction.Operate(task, TaskOperation.DELETE))
    })
}

@Composable
private fun TaskDetails(
    state: TasksUiState,
    onAction: (TasksAction) -> Unit,
    onOpenRoute: (String) -> Unit,
) {
    val task = state.selected ?: return
    AlertDialog(
        onDismissRequest = { onAction(TasksAction.Close) },
        title = { Text("Task details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(task.text)
                Text("${task.status} · ${task.timezone}")
                task.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                task.conversationId?.let { id ->
                    TextButton(onClick = {
                        onAction(TasksAction.Close)
                        onOpenRoute("chat/$id")
                    }) { Text("Open conversation") }
                }
                TaskHistory(state, task) { onAction(TasksAction.Details(task)) }
                Text("An AI run may need approval. Open its conversation to review or stop it.")
            }
        },
        confirmButton = { TextButton(onClick = { onAction(TasksAction.Close) }) { Text("Close") } },
    )
}

@Composable
private fun TaskHistory(
    state: TasksUiState,
    task: ScheduledTask,
    refresh: () -> Unit,
) {
    Text("Execution history", style = MaterialTheme.typography.titleSmall)
    TextButton(enabled = !state.historyLoading, onClick = refresh) { Text("Refresh history") }
    if (state.historyLoading) CircularProgressIndicator()
    state.historyError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (!state.historyLoading && state.historyError == null && state.executions.isEmpty()) Text("No executions yet.")

    state.executions.forEach { execution ->
        Text("${execution.status} · ${scheduledTaskTime(execution.startedAt, task.timezone)}")
        execution.error?.let { Text(it) }
    }
}
