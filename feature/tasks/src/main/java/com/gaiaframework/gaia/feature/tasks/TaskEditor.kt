package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.gaia.core.model.ScheduledTaskDraft
import com.gaiaframework.gaia.core.model.TaskRepeat
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun TaskEditor(
    state: TasksUiState,
    onAction: (TasksAction) -> Unit,
) {
    val draft = state.draft ?: return
    val change: (ScheduledTaskDraft) -> Unit = { onAction(TasksAction.Draft(it)) }
    val editing = state.original != null
    Dialog(onDismissRequest = { onAction(TasksAction.Close) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier =
                Modifier
                    .padding(16.dp)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .fillMaxHeight(.9f),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (editing) "Edit task" else "New scheduled task", style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TaskMessageFields(draft, editing, state.busy, change)

                    TaskScheduleFields(draft, !state.busy, change)
                    TaskDestinationFields(state, change)
                    if (draft.ai) {
                        Text(
                            "Model: ${draft.model.ifBlank { "Conversation / server default" }}. Existing AI settings are preserved.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                state.error?.let { message ->
                    Text(
                        message,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { onAction(TasksAction.Close) }, enabled = !state.busy) { Text("Cancel") }
                    Button(onClick = { onAction(TasksAction.Save) }, enabled = !state.busy) {
                        Text(if (state.busy) "Saving…" else "Save task")
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskMessageFields(
    draft: ScheduledTaskDraft,
    editing: Boolean,
    busy: Boolean,
    change: (ScheduledTaskDraft) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = !draft.ai,
            onClick = { change(draft.copy(ai = false)) },
            enabled = !editing && !busy,
            label = { Text("Reminder") },
        )
        FilterChip(
            selected = draft.ai,
            onClick = { change(draft.copy(ai = true)) },
            enabled = !editing && !busy,
            label = { Text("AI task") },
        )
    }
    val help =
        if (draft.ai) {
            "GAIA runs these instructions later. Normal AI usage and approvals apply."
        } else {
            "Deliver your message without AI generation."
        }
    Text(help, style = MaterialTheme.typography.bodySmall)

    OutlinedTextField(
        value = draft.text,
        onValueChange = { change(draft.copy(text = it)) },
        enabled = !busy,
        label = { Text(if (draft.ai) "Instructions" else "Reminder message") },
        minLines = 3,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun TaskDestinationFields(
    state: TasksUiState,
    change: (ScheduledTaskDraft) -> Unit,
) {
    val draft = state.draft ?: return
    val enabled = state.original == null && !state.busy
    Text("Deliver results to", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = !draft.existingConversation,
            onClick = { change(draft.copy(existingConversation = false)) },
            enabled = enabled,
            label = { Text("New task conversation") },
        )
        FilterChip(
            selected = draft.existingConversation,
            onClick = { change(draft.copy(existingConversation = true)) },
            enabled = enabled,
            label = { Text("Existing conversation") },
        )
    }
    if (draft.existingConversation) {
        val options = state.conversations.map { it.id to it.title }.toMutableList()
        if (draft.conversationId.isNotBlank() && options.none { it.first == draft.conversationId }) {
            options.add(draft.conversationId to "Original conversation")
        }
        TaskChoice("Conversation", draft.conversationId, options, enabled) { change(draft.copy(conversationId = it)) }
    } else {
        Text("GAIA creates a separate chat when the task first runs.", style = MaterialTheme.typography.bodySmall)
    }
    if (state.original != null) {
        Text("Existing tasks keep their destination and delivery channels.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TaskScheduleFields(
    draft: ScheduledTaskDraft,
    enabled: Boolean,
    change: (ScheduledTaskDraft) -> Unit,
) {
    var datePicker by remember { mutableStateOf(false) }
    var timePicker by remember { mutableStateOf(false) }
    TaskChoice("Schedule", draft.repeat.name, TaskRepeat.entries.map { it.name to it.label }, enabled) {
        change(draft.copy(repeat = TaskRepeat.valueOf(it)))
    }
    if (draft.repeat == TaskRepeat.CUSTOM) {
        OutlinedTextField(
            value = draft.cron,
            onValueChange = { change(draft.copy(cron = it)) },
            label = { Text("Cron expression") },
            supportingText = { Text("Seconds, minutes, hours, day, month, weekday.") },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (draft.repeat == TaskRepeat.ONCE || draft.repeat == TaskRepeat.WEEKLY) {
                OutlinedButton(onClick = { datePicker = true }, enabled = enabled) {
                    Text("Date: ${draft.localTime.toLocalDate()}")
                }
            }
            OutlinedButton(onClick = { timePicker = true }, enabled = enabled) {
                Text("Time: ${draft.localTime.format(DateTimeFormatter.ofPattern("HH:mm"))}")
            }
        }
        if (draft.repeat == TaskRepeat.WEEKLY) Text("Repeats on ${draft.localTime.dayOfWeek.name.lowercase()}.")
    }
    OutlinedTextField(
        value = draft.timezone,
        onValueChange = { change(draft.copy(timezone = it)) },
        label = { Text("Timezone") },
        supportingText = { Text("Times above use this timezone, including daylight-saving changes.") },
        enabled = enabled,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    if (datePicker) TaskDatePicker(draft, { datePicker = false }, change)
    if (timePicker) TaskTimePicker(draft, { timePicker = false }, change)
}

@Composable
private fun TaskChoice(
    label: String,
    selected: String,
    options: List<Pair<String, String>>,
    enabled: Boolean,
    onChange: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text(options.firstOrNull { it.first == selected }?.second ?: "Choose $label")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = {
                    expanded = false
                    onChange(value)
                })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskDatePicker(
    draft: ScheduledTaskDraft,
    dismiss: () -> Unit,
    change: (ScheduledTaskDraft) -> Unit,
) {
    val initialDate =
        draft.localTime
            .toLocalDate()
            .atStartOfDay()
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
    val picker = rememberDatePickerState(initialSelectedDateMillis = initialDate)
    DatePickerDialog(onDismissRequest = dismiss, confirmButton = {
        TextButton(onClick = {
            picker.selectedDateMillis?.let {
                val date = LocalDate.ofEpochDay(it / 86_400_000)
                change(draft.copy(localTime = date.atTime(draft.localTime.toLocalTime())))
            }
            dismiss()
        }) { Text("Set date") }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } }) { DatePicker(picker) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskTimePicker(
    draft: ScheduledTaskDraft,
    dismiss: () -> Unit,
    change: (ScheduledTaskDraft) -> Unit,
) {
    val picker = rememberTimePickerState(initialHour = draft.localTime.hour, initialMinute = draft.localTime.minute, is24Hour = true)
    AlertDialog(onDismissRequest = dismiss, title = { Text("Time") }, text = { TimePicker(picker) }, confirmButton = {
        TextButton(onClick = {
            change(draft.copy(localTime = draft.localTime.withHour(picker.hour).withMinute(picker.minute)))
            dismiss()
        }) { Text("Set time") }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}
