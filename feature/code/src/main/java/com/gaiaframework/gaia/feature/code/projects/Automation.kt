package com.gaiaframework.gaia.feature.code.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.CodeSchedule
import com.gaiaframework.code.HostedCi
import com.gaiaframework.code.ScheduleChange
import com.gaiaframework.code.ciLabel
import com.gaiaframework.gaia.feature.code.CodeState
import com.gaiaframework.gaia.feature.code.CodeViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

private val CodeRoutine.scheduleAction get() = if (schedule == null) "Schedule runs" else "Cancel schedule"

@Composable
internal fun AutomationDialogs(
    state: CodeState,
    model: CodeViewModel,
) {
    if (state.catalog != null && state.permissions != null) {
        Routines(state.catalog, state.permissions, state.locked, model)
    }
    state.hosted?.let { HostedChecks(it, state.detail?.commitSha, model.inspectCi) }
}

@Composable
private fun Routines(
    catalog: List<CodeRoutine>,
    access: CodeCapabilities,
    busy: Boolean,
    model: CodeViewModel,
) {
    var selected by remember(catalog, access) { mutableStateOf<CodeRoutine?>(null) }
    val choice = selected
    var scheduling by remember(choice) { mutableStateOf(false) }
    val close = { if (!busy) model.catalog(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (choice == null) "Approved routines" else "Review routine") },
        text = {
            key(choice) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (choice == null) {
                        RoutineList(catalog, access) { selected = it }
                    } else {
                        ApprovedDefinition(choice, access, catalog)
                        if (scheduling) {
                            RoutineSchedule(choice, access, busy, model.schedule)
                        } else {
                            RecentRuns(choice, busy) { id ->
                                close()
                                model.refresh(requested = id)
                            }
                            TextButton({ scheduling = true }, enabled = !busy) {
                                Text(choice.scheduleAction)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (choice == null) {
                TextButton(close, enabled = !busy) { Text("Done") }
            } else if (!scheduling) {
                RunRoutineButton(choice, busy, model.runRoutine)
            }
        },
        dismissButton = {
            if (choice != null) TextButton({ if (scheduling) scheduling = false else selected = null }, enabled = !busy) { Text("Back") }
        },
    )
}

@Composable
private fun RunRoutineButton(
    routine: CodeRoutine,
    busy: Boolean,
    run: (CodeRoutine) -> Unit,
) {
    Button({ run(routine) }, enabled = !busy && routine.ready) { Text("Run once") }
}

@Composable
private fun RoutineList(
    catalog: List<CodeRoutine>,
    access: CodeCapabilities,
    select: (CodeRoutine) -> Unit,
) {
    val available = catalog.filter { it.target(access) != null }
    if (available.isEmpty()) Text("No approved routines for your current repositories.")
    available.forEach { item ->
        OutlinedCard({ select(item) }, Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall)
                Text("${item.target(access)?.name} · ${item.kind}", style = MaterialTheme.typography.bodySmall)
                item.schedule?.let { Text(nextRun(it), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun ApprovedDefinition(
    item: CodeRoutine,
    access: CodeCapabilities,
    catalog: List<CodeRoutine>,
) {
    val target = item.target(access) ?: return
    Text(item.name, style = MaterialTheme.typography.titleMedium)
    item.requirement(catalog)?.let { Text(it) }
    Text("${target.name} · ${target.branch}\n${target.host} · ${target.id}")
    Text(if (item.checksOnly) "Configured checks · No model" else "${item.kind} · ${item.model}")
    if (item.prompt.isNotBlank()) {
        Text("Approved instructions", style = MaterialTheme.typography.labelLarge)
        Text(item.prompt)
    }
    Text("No changes will be published automatically.", style = MaterialTheme.typography.bodySmall)
    item.schedule?.let { Text("Every ${it.intervalMinutes} minutes · ${it.remaining} remaining\n${nextRun(it)}") }
}

@Composable
private fun RecentRuns(
    routine: CodeRoutine,
    busy: Boolean,
    open: (String) -> Unit,
) {
    val runs = routine.history
    if (runs.isEmpty()) return
    Text("Recent runs", style = MaterialTheme.typography.titleSmall)
    runs.forEach { run ->
        OutlinedCard({ open(run.id) }, Modifier.fillMaxWidth(), enabled = !busy) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${run.state.replaceFirstChar { it.uppercase() }} · ${run.checkLabel}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Open session · ${localTime(run.updatedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private fun nextRun(batch: CodeSchedule): String = "Next run · ${localTime(batch.nextAt)}"

private fun localTime(value: String): String {
    val next =
        try {
            val date = Instant.parse(value).atZone(ZoneId.systemDefault())
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).format(date)
        } catch (_: DateTimeParseException) {
            value
        }
    return next
}

@Composable
private fun RoutineSchedule(
    item: CodeRoutine,
    access: CodeCapabilities,
    busy: Boolean,
    submit: (ScheduleChange) -> Unit,
) {
    val active = item.schedule
    if (active == null) {
        ScheduleInputs(busy) { minutes, runs -> submit(ScheduleChange.create(item, access, minutes, runs)) }
    } else {
        Text("Cancel the ${active.remaining} remaining runs? Tasks already started will continue.")
        Button({ submit(ScheduleChange.cancel(item, access)) }, enabled = !busy && active.id.isNotBlank()) { Text("Confirm cancellation") }
    }
}

@Composable
private fun ScheduleInputs(
    busy: Boolean,
    confirm: (Int, Int) -> Unit,
) {
    var interval by remember { mutableStateOf("1440") }
    var count by remember { mutableStateOf("1") }
    val minutes = interval.toIntOrNull() ?: 0
    val runs = count.toIntOrNull() ?: 0
    val validInterval = minutes in ScheduleChange.minutes
    val validCount = runs in ScheduleChange.runs
    val numeric = KeyboardOptions(keyboardType = KeyboardType.Number)
    OutlinedTextField(
        interval,
        { interval = it },
        enabled = !busy,
        singleLine = true,
        label = { Text("Interval in minutes") },
        supportingText = { Text("60–10,080 minutes") },
        isError = !validInterval,
        keyboardOptions = numeric,
    )
    OutlinedTextField(
        count,
        { count = it },
        enabled = !busy,
        singleLine = true,
        label = { Text("Number of runs") },
        supportingText = { Text("1–30 runs") },
        isError = !validCount,
        keyboardOptions = numeric,
    )
    if (validInterval && validCount) {
        Text(if (runs == 1) "One run in $minutes minutes." else "$runs runs, every $minutes minutes.")
    }
    Button({ confirm(minutes, runs) }, enabled = !busy && validInterval && validCount) { Text("Confirm schedule") }
}

@Composable
internal fun HostedChecks(
    result: HostedCi,
    commit: String?,
    inspect: (Boolean) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { inspect(false) },
        title = { Text("GitHub checks · ${ciLabel(result.state)}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Last push · ${result.sha}", style = MaterialTheme.typography.bodySmall)
                if (commit != null && commit != result.sha) Text("These checks cover an earlier commit.")
                if (result.checks.isEmpty()) Text("GitHub hasn’t reported any checks for this push.")
                result.checks.forEach { check ->
                    Column {
                        Text(check.name, style = MaterialTheme.typography.titleSmall)
                        val colors = MaterialTheme.colorScheme
                        Text(ciLabel(check.status), color = if (check.status == "failed") colors.error else colors.onSurfaceVariant)
                    }
                }
                if (result.truncated) Text("Only part of the check list is available.")
            }
        },
        confirmButton = { TextButton({ inspect(false) }) { Text("Done") } },
        dismissButton = { TextButton({ inspect(true) }) { Text("Refresh checks") } },
    )
}
