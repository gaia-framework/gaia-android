package com.gaiaframework.gaia.feature.integrations.desk

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.NewDeskFollowUp
import com.gaiaframework.gaia.core.model.desk.followUpDueAt
import com.gaiaframework.gaia.feature.integrations.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun FollowUpReview(
    original: DeskEntry,
    sender: DeskAccount,
    enabled: Boolean,
    track: (NewDeskFollowUp) -> Unit,
) {
    val zone = remember(original) { ZoneId.systemDefault().takeIf { it.id in ZoneId.getAvailableZoneIds() } ?: ZoneId.of("UTC") }
    var date by remember(original) { mutableStateOf<LocalDate?>(null) }
    var time by remember(original) { mutableStateOf<LocalTime?>(null) }
    val dueAt = date?.let { day -> time?.let { followUpDueAt(day.atTime(it), zone, Instant.now()) } }
    val recipient = requireNotNull(original.followUpEmail)
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(original.title, style = MaterialTheme.typography.titleMedium)
            Text(sender.label)
            Text(stringResource(R.string.desk_follow_recipient, recipient))
            Text(original.detail)
            Text(zone.id, style = MaterialTheme.typography.labelLarge)
            DeadlinePicker(date, time, { date = it }, { time = it })
            if (date != null && time != null && dueAt == null) {
                Text(stringResource(R.string.desk_follow_invalid), color = MaterialTheme.colorScheme.error)
            }
            Text(stringResource(R.string.desk_follow_consent), style = MaterialTheme.typography.bodySmall)
            Button(onClick = {
                track(
                    NewDeskFollowUp(
                        sender.provider,
                        requireNotNull(sender.id),
                        original.id,
                        requireNotNull(original.version),
                        recipient,
                        requireNotNull(dueAt).toString(),
                        zone.id,
                    ),
                )
            }, enabled = enabled && dueAt != null, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.desk_follow_confirm))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeadlinePicker(
    day: LocalDate?,
    clock: LocalTime?,
    setDate: (LocalDate) -> Unit,
    setTime: (LocalTime) -> Unit,
) {
    var date by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ date = true }) {
            Text(day?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) ?: stringResource(R.string.desk_follow_date))
        }
        OutlinedButton({ time = true }) { Text(clock?.toString() ?: stringResource(R.string.desk_follow_time)) }
    }
    if (date) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = day?.atStartOfDay()?.toInstant(ZoneOffset.UTC)?.toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { date = false },
            confirmButton = {
                TextButton({
                    picker.selectedDateMillis?.let { setDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    date = false
                }, enabled = picker.selectedDateMillis != null) { Text(stringResource(R.string.desk_done)) }
            },
            dismissButton = { TextButton({ date = false }) { Text(stringResource(R.string.desk_cancel)) } },
        ) { DatePicker(picker) }
    }
    if (time) {
        DeskTimeInput(clock, { time = false }) {
            setTime(it)
            time = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeskTimeInput(
    clock: LocalTime?,
    dismiss: () -> Unit,
    change: (LocalTime) -> Unit,
) {
    val picker = rememberTimePickerState(initialHour = clock?.hour ?: 9, initialMinute = clock?.minute ?: 0, is24Hour = true)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.desk_follow_time)) },
        text = { TimeInput(picker) },
        confirmButton = {
            TextButton({ change(LocalTime.of(picker.hour, picker.minute)) }) { Text(stringResource(R.string.desk_done)) }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.desk_cancel)) } },
    )
}
