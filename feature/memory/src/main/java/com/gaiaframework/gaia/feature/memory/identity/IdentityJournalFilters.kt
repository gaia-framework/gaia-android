package com.gaiaframework.gaia.feature.memory.identity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.IdentityFilter
import com.gaiaframework.gaia.core.model.IdentityKind
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@Composable
internal fun IdentityJournalFilters(
    filter: IdentityFilter,
    enabled: Boolean,
    apply: (IdentityFilter) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide filters" else "More filters") }
    if (!expanded) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        GaiaChoicePicker(
            "Entry type",
            filter.kind?.name.orEmpty(),
            listOf(GaiaChoice("", "All entries")) + IdentityKind.entries.map { GaiaChoice(it.name, it.label()) },
            enabled = enabled,
        ) { apply(filter.copy(kind = it.takeIf(String::isNotEmpty)?.let(IdentityKind::valueOf))) }
        GaiaChoicePicker(
            "Author",
            filter.author.orEmpty(),
            listOf(
                GaiaChoice("", "All authors"),
                GaiaChoice("identity", "Identity"),
                GaiaChoice("owner", "Owner"),
                GaiaChoice("shared", "Shared lesson"),
            ),
            enabled = enabled,
        ) { apply(filter.copy(author = it.ifBlank { null })) }
        GaiaChoicePicker(
            "Status",
            filter.status.orEmpty(),
            listOf(GaiaChoice("", "All statuses"), GaiaChoice("active", "Active"), GaiaChoice("retired", "Retired")),
            enabled = enabled,
        ) { apply(filter.copy(status = it.ifBlank { null })) }
        JournalDates(filter, enabled, apply)
    }
}

@Composable
private fun JournalDates(
    filter: IdentityFilter,
    enabled: Boolean,
    apply: (IdentityFilter) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val start = filter.from?.let { Instant.parse(it).atZone(zone).toLocalDate() }
    val end =
        filter.to?.let {
            Instant
                .parse(it)
                .atZone(zone)
                .toLocalDate()
                .minusDays(1)
        }
    var pickingStart by rememberSaveable { mutableStateOf<Boolean?>(null) }
    DateControls(start, end, enabled, { pickingStart = it }, { apply(filter.copy(from = null, to = null)) })
    pickingStart?.let { first ->
        JournalDateDialog(
            if (first) start else end,
            if (first) null else start,
            if (first) end else null,
            { pickingStart = null },
        ) { selected ->
            pickingStart = null
            val boundary = (if (first) selected else selected.plusDays(1)).atStartOfDay(zone).toInstant().toString()
            apply(if (first) filter.copy(from = boundary) else filter.copy(to = boundary))
        }
    }
}

@Composable
private fun DateControls(
    start: LocalDate?,
    end: LocalDate?,
    enabled: Boolean,
    pick: (Boolean) -> Unit,
    clear: () -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { pick(true) }, enabled = enabled) { Text("From " + (start ?: "any date")) }
        OutlinedButton(onClick = { pick(false) }, enabled = enabled) { Text("Through " + (end ?: "any date")) }
        if (start != null ||
            end != null
        ) {
            TextButton(onClick = clear, enabled = enabled) { Text("Clear dates") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JournalDateDialog(
    initial: LocalDate?,
    min: LocalDate?,
    max: LocalDate?,
    dismiss: () -> Unit,
    select: (LocalDate) -> Unit,
) {
    val picker = rememberDatePickerState(initialSelectedDateMillis = initial?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli())
    val day = picker.selectedDateMillis?.let { Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate() }
    val valid = day != null && (min == null || day >= min) && (max == null || day <= max)
    DatePickerDialog(onDismissRequest = dismiss, confirmButton = {
        TextButton(onClick = { day?.let(select) }, enabled = valid) { Text("Apply date") }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } }) {
        DatePicker(state = picker)
    }
}
