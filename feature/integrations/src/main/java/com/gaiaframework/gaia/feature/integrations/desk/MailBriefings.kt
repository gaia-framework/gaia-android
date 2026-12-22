package com.gaiaframework.gaia.feature.integrations.desk

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.desk.DeskBriefing
import com.gaiaframework.gaia.core.model.desk.DeskBriefingSchedule
import com.gaiaframework.gaia.feature.integrations.R
import java.time.LocalTime
import java.time.ZoneId

@Composable
internal fun MailBriefings(
    state: DeskState,
    accounts: List<DeskAccount>,
    action: (BriefingAction) -> Unit,
) {
    val briefings = requireNotNull(state.briefings)
    val enabled = !state.busy && !state.locked
    val options = accounts.filter(briefings::eligible)
    var selected by remember(briefings) { mutableStateOf<DeskAccount?>(null) }
    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { DeskGuidance(R.string.desk_briefing_hint) }
        val rows = briefings.items ?: return@LazyColumn
        items(rows, key = { it.id }) { row ->
            BriefingCard(row, accounts, enabled) { action(BriefingAction.Remove(row)) }
        }
        if (options.isNotEmpty() || rows.isEmpty()) {
            item { DeskSectionHeading(R.string.desk_briefing_add) }
            item { DeskAccountPicker(options, selected, enabled) { selected = it } }
        }
        selected?.takeIf { it in options }?.let { account ->
            item { BriefingForm(account, enabled) { action(BriefingAction.Create(account, it)) } }
        }
    }
}

@Composable
private fun BriefingForm(
    account: DeskAccount,
    enabled: Boolean,
    create: (DeskBriefingSchedule) -> Unit,
) {
    val zone = remember(account) { ZoneId.systemDefault().takeIf { it.id in ZoneId.getAvailableZoneIds() }?.id ?: "UTC" }
    var clock by remember(account) { mutableStateOf(LocalTime.of(9, 0)) }
    var hours by remember(account) { mutableIntStateOf(24) }
    var weekdays by remember(account) { mutableStateOf(true) }
    var picker by remember(account) { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(account.label, style = MaterialTheme.typography.titleMedium)
            OutlinedButton({ picker = true }, enabled = enabled) {
                Text(stringResource(R.string.desk_briefing_time, clock.toString(), zone))
            }
            Text(stringResource(R.string.desk_briefing_repeat), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true, false).forEach { week ->
                    FilterChip(weekdays == week, { weekdays = week }, { Text(dayLabel(week)) }, enabled = enabled)
                }
            }
            Text(stringResource(R.string.desk_briefing_period), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(12, 24).forEach { span ->
                    FilterChip(hours == span, { hours = span }, { Text(lookbackLabel(span)) }, enabled = enabled)
                }
            }
            Text(stringResource(R.string.desk_briefing_consent), style = MaterialTheme.typography.bodySmall)
            Button(onClick = {
                create(DeskBriefingSchedule(account.provider, requireNotNull(account.id), zone, clock.toString(), hours, weekdays))
            }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.desk_briefing_start))
            }
        }
    }
    if (picker) {
        DeskTimeInput(clock, { picker = false }) {
            clock = it
            picker = false
        }
    }
}

@Composable
private fun BriefingCard(
    briefing: DeskBriefing,
    accounts: List<DeskAccount>,
    enabled: Boolean,
    remove: () -> Unit,
) {
    val schedule = briefing.schedule
    val label = accounts.firstOrNull(schedule::matches)?.label ?: schedule.provider
    var confirm by remember(briefing) { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.desk_briefing_time, schedule.localTime, schedule.timeZone))
            Text(dayLabel(schedule.weekdaysOnly) + " · " + lookbackLabel(schedule.lookbackHours))
            Text(briefingStatus(briefing), color = MaterialTheme.colorScheme.primary)
            briefing.checkedAt?.let { Text(stringResource(R.string.desk_follow_checked, deskTime(it))) }
            if (confirm) {
                Text(stringResource(R.string.desk_briefing_confirm))
                Button(remove, enabled = enabled) { Text(stringResource(R.string.desk_briefing_remove)) }
                TextButton({ confirm = false }) { Text(stringResource(R.string.desk_cancel)) }
            } else {
                TextButton({ confirm = true }, enabled = enabled) { Text(stringResource(R.string.desk_briefing_stop)) }
            }
        }
    }
}

@Composable
private fun dayLabel(weekdays: Boolean) = stringResource(if (weekdays) R.string.desk_briefing_weekdays else R.string.desk_briefing_daily)

@Composable
private fun lookbackLabel(hours: Int) = pluralStringResource(R.plurals.desk_briefing_hours, hours, hours)

@Composable
private fun briefingStatus(item: DeskBriefing): String {
    val count = item.unread
    return when {
        item.status == "scheduled" -> stringResource(R.string.desk_briefing_scheduled)
        item.status != "available" || count == null || count < 0 -> stringResource(R.string.desk_briefing_unavailable)
        item.partial -> pluralStringResource(R.plurals.desk_briefing_partial, count, count)
        else -> pluralStringResource(R.plurals.desk_briefing_unread, count, count)
    }
}
