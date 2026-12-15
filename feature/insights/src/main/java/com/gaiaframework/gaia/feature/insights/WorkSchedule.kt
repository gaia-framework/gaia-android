package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones
import com.gaiaframework.gaia.core.model.insights.ScheduleError
import com.gaiaframework.gaia.core.model.insights.WorkHours
import com.gaiaframework.gaia.core.model.insights.scheduleError
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

private fun Int.dayName(style: TextStyle = TextStyle.SHORT) = DayOfWeek.of(this).getDisplayName(style, Locale.getDefault())

internal fun List<WorkHours>.summary(): String =
    groupBy { it.start to it.end }.values.joinToString("\n") { days ->
        val first = days.first()
        val label =
            if (days.size > 2 && days.last().day - first.day == days.size - 1) {
                "${first.day.dayName()}–${days.last().day.dayName()}"
            } else {
                days.joinToString(", ") { it.day.dayName() }
            }
        "$label · ${first.start}–${first.end}" + if (first.overnight) " next day" else ""
    }

@Composable
internal fun WorkScheduleSettings(
    state: InsightsUiState,
    save: (ContinuityChange) -> Unit,
) {
    val current = state.continuity ?: return
    val hours = current.workSchedule ?: return
    val zone = state.zoneName
    var editing by remember(state.scope, current.revision, zone) { mutableStateOf(false) }
    Text("Working hours · $zone", style = MaterialTheme.typography.titleSmall)
    Text(hours.summary(), style = MaterialTheme.typography.bodyMedium)
    if (InsightTimeZones.resolve(zone) == null) {
        val location = if (current.timeZone != null) "Edit working hours" else "Insight settings → Schedule"
        Text("Choose a supported zone or UTC in $location.", color = MaterialTheme.colorScheme.error)
    }
    TextButton({ editing = true }, enabled = !state.busy) { Text("Edit working hours") }
    if (editing) {
        HoursEditor(WorkingPlan(hours, zone, current.timeZone != null), !state.busy, { editing = false }) {
            editing = false
            save(it)
        }
    }
}

private data class WorkingPlan(
    val hours: List<WorkHours>,
    val zone: String,
    val canChooseZone: Boolean,
) {
    fun changes(
        draft: List<WorkHours>,
        selectedZone: String,
    ): ContinuityChange.Settings? {
        val changedHours = draft.takeIf { it != hours }
        val changedZone = selectedZone.takeIf { canChooseZone && it != zone }
        if (changedZone == null && changedHours == null) return null
        if (InsightTimeZones.resolve(selectedZone) == null) return null
        return ContinuityChange.Settings(workSchedule = changedHours, timeZone = changedZone)
    }
}

@Composable
private fun HoursEditor(
    initial: WorkingPlan,
    enabled: Boolean,
    close: () -> Unit,
    save: (ContinuityChange.Settings) -> Unit,
) {
    var zone by remember { mutableStateOf(initial.zone) }
    var days by remember { mutableStateOf(initial.hours.associateBy { it.day }) }
    var selected by remember { mutableStateOf(days.keys) }
    val hours = selected.sorted().map { days[it] ?: WorkHours(it) }
    val problem = hours.scheduleError()
    val change = initial.changes(hours, zone).takeIf { problem == null }
    ReviewDialog(
        title = "Working hours",
        close = close,
        actions = {
            if (problem != null) {
                Text(
                    problem.explanation(),
                    Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            TextButton(close) { Text("Cancel") }
            Button({ change?.let(save) }, enabled = enabled && change != null) { Text("Save hours") }
        },
    ) {
        item {
            if (initial.canChooseZone) {
                InsightZonePicker(zone, enabled) { zone = it }
            } else {
                Text("All goals · $zone", style = MaterialTheme.typography.labelLarge)
                Text("Change the time zone in Insight settings → Schedule.", style = MaterialTheme.typography.bodyMedium)
            }
        }
        item {
            Text("Workdays", style = MaterialTheme.typography.titleSmall)
            Text(
                "Choose when GAIA can plan work. An earlier end time means the shift finishes the next day.",
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CopyHours(hours) { days = days + it }
                TextButton({
                    days = WorkHours.weekdays.associateBy { it.day }
                    selected = days.keys
                }) { Text("Reset to weekdays, 09:00–17:00") }
            }
        }
        items(7) { index ->
            val day = index + 1
            WorkDay(
                days[day] ?: WorkHours(day),
                day in selected,
                { selected = if (it) selected + day else selected - day },
                { days = days + (day to it) },
            )
        }
    }
}

@Composable
private fun CopyHours(
    selected: List<WorkHours>,
    copy: (Map<Int, WorkHours>) -> Unit,
) {
    if (selected.size < 2) return
    val first = selected.first()
    val others = selected.drop(1)
    TextButton(
        onClick = { copy(others.associate { it.day to first.copy(day = it.day) }) },
        enabled = others.any { it.start != first.start || it.end != first.end },
    ) {
        Text("Copy ${first.day.dayName(TextStyle.FULL)} to selected days")
    }
}

private fun ScheduleError.explanation() =
    when (this) {
        ScheduleError.Days -> "Choose at least one workday."
        ScheduleError.Time -> "Choose a valid time for each shift."
        ScheduleError.Equal -> "Choose different start and end times."
        ScheduleError.Overlap -> "An overnight shift overlaps the next workday."
    }

@Composable
private fun WorkDay(
    hours: WorkHours,
    active: Boolean,
    toggle: (Boolean) -> Unit,
    change: (WorkHours) -> Unit,
) {
    val day = hours.day.dayName(TextStyle.FULL)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(active, role = Role.Checkbox, onValueChange = toggle),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(active, null)
        Text(day, style = MaterialTheme.typography.titleSmall)
    }
    if (active) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClockButton(day, "Start", hours.start) { change(hours.copy(start = it)) }
            ClockButton(day, "End", hours.end) { change(hours.copy(end = it)) }
        }
        if (hours.overnight) Text("Ends the next day", style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClockButton(
    day: String,
    label: String,
    value: String,
    change: (String) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    OutlinedButton({ choosing = true }, Modifier.semantics { contentDescription = "$day $label $value" }) {
        Text("$label $value")
    }
    if (!choosing) return
    val time = LocalTime.parse(value)
    val picker = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("$day · $label") },
        text = { TimeInput(picker) },
        confirmButton = {
            TextButton({
                change(LocalTime.of(picker.hour, picker.minute).toString())
                choosing = false
            }) { Text("Set time") }
        },
        dismissButton = { TextButton({ choosing = false }) { Text("Cancel") } },
    )
}
