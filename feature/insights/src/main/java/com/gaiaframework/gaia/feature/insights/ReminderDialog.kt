package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightReminder
import com.gaiaframework.gaia.core.model.insights.ReminderTiming
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

@Composable
internal fun ReminderDialog(
    entry: Insight,
    prefs: InsightPreferences,
    enabled: Boolean,
    close: () -> Unit,
    preview: (InsightReminder) -> Unit,
) {
    val zone = prefs.insightZone()
    val due = entry.confirmedDueAt?.instant()
    if (zone == null || (entry.confirmedDueAt != null && due == null)) {
        AlertDialog(
            onDismissRequest = close,
            title = { Text("Check reminder time") },
            text = { Text("Refresh this insight and check your time zone before scheduling.") },
            confirmButton = { TextButton(close) { Text("Close") } },
        )
        return
    }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = Instant.now()
        }
    }
    var custom by remember(zone) {
        mutableStateOf(
            now
                .plusSeconds(3600)
                .atZone(zone)
                .toLocalDateTime()
                .truncatedTo(ChronoUnit.MINUTES),
        )
    }
    val options = ReminderOptions(now, due, zone, custom)
    var selected by remember(due, zone) { mutableStateOf(options.choices.first()) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Reminder time") },
        text = { ReminderChoices(options, selected, { selected = it }, { custom = it }) },
        confirmButton = {
            Button({
                options.copy(now = Instant.now()).request(selected)?.let(preview)
            }, enabled = enabled && options.request(selected) != null) { Text("Preview reminder") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

@Composable
private fun ReminderChoices(
    options: ReminderOptions,
    selected: ReminderTiming,
    select: (ReminderTiming) -> Unit,
    change: (LocalDateTime) -> Unit,
) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Times in ${options.zone}. Preview first. Confirming starts a new chat for approval.")
        if (options.deadline == null) Text("This insight has no confirmed deadline.")
        Column(Modifier.selectableGroup()) {
            options.choices.forEach { choice ->
                val allowed = choice == ReminderTiming.Custom || options.request(choice) != null
                val checked = choice == selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(checked, enabled = allowed, role = Role.RadioButton) { select(choice) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(checked, null, enabled = allowed)
                    Column {
                        Text(choice.label(), style = MaterialTheme.typography.titleSmall)
                        val time = options.target(choice)?.inZone(options.zone)
                        val caption = reminderCaption(allowed, time)
                        Text(caption, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (selected == ReminderTiming.Custom) DateTimeFields(options.custom, change)
        if (options.request(selected) == null) {
            Text(
                "Choose a future time within 365 days, no later than the deadline. Avoid hours skipped or repeated by a clock change.",
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private fun reminderCaption(
    allowed: Boolean,
    time: String?,
): String =
    when {
        time == null -> "Unavailable"
        !allowed -> "Unavailable · $time"
        else -> time
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateTimeFields(
    value: LocalDateTime,
    change: (LocalDateTime) -> Unit,
) {
    var date by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ date = true }) { Text("Choose date") }
        OutlinedButton({ time = true }) { Text("Choose time") }
    }
    if (date) {
        val picker =
            rememberDatePickerState(
                initialSelectedDateMillis =
                    value
                        .toLocalDate()
                        .atStartOfDay()
                        .toInstant(ZoneOffset.UTC)
                        .toEpochMilli(),
            )
        DatePickerDialog(
            onDismissRequest = { date = false },
            confirmButton = {
                TextButton({
                    picker.selectedDateMillis?.let {
                        change(LocalDate.ofEpochDay(it / 86_400_000).atTime(value.toLocalTime()))
                    }
                    date = false
                }, enabled = picker.selectedDateMillis != null) { Text("Set date") }
            },
            dismissButton = { TextButton({ date = false }) { Text("Cancel") } },
        ) { DatePicker(picker) }
    }
    if (time) {
        val picker = rememberTimePickerState(initialHour = value.hour, initialMinute = value.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { time = false },
            title = { Text("Time · 24 hours") },
            text = { TimeInput(picker) },
            confirmButton = {
                TextButton({
                    change(value.withHour(picker.hour).withMinute(picker.minute))
                    time = false
                }) { Text("Set time") }
            },
            dismissButton = { TextButton({ time = false }) { Text("Cancel") } },
        )
    }
}
