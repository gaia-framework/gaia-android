package com.gaiaframework.gaia.feature.integrations.desk

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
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
import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.DeskFollowUp
import com.gaiaframework.gaia.core.model.desk.mailDeadline
import com.gaiaframework.gaia.feature.integrations.R
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun FollowUps(
    state: DeskState,
    accounts: List<DeskAccount>,
    model: DeskViewModel,
    action: (FollowAction) -> Unit,
) {
    val tracking = requireNotNull(state.followUps)
    val enabled = !state.busy && !state.locked
    val options = accounts.filter { it.canReply }
    val sender = tracking.account?.takeIf { it in options }
    var selected by remember(tracking) { mutableStateOf<DeskEntry?>(null) }
    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { DeskGuidance(R.string.desk_follow_hint) }
        val rows = tracking.items ?: return@LazyColumn
        item { DeskSectionHeading(R.string.desk_follow_add) }
        item { DeskAccountPicker(options, sender, enabled) { action(FollowAction.Sent(it)) } }
        if (sender != null) {
            item { SentSelection(tracking, selected, enabled) { selected = it } }
            selected?.let { entry ->
                item { FollowUpReview(entry, sender, enabled) { action(FollowAction.Track(it)) } }
            }
        }
        item {
            DeskSectionHeading(R.string.desk_follow_list)
            if (rows.isEmpty()) Text(stringResource(R.string.desk_follow_empty))
        }
        items(rows, key = { it.id }) { row ->
            FollowUpCard(row, accounts, enabled, model) { action(FollowAction.Stop(row)) }
        }
    }
}

@Composable
private fun SentSelection(
    tracking: FollowUpState,
    selected: DeskEntry?,
    enabled: Boolean,
    select: (DeskEntry?) -> Unit,
) {
    val sent = tracking.sent ?: return
    if (sent.partial) Text(stringResource(R.string.desk_partial))
    if (selected != null) {
        TextButton({ select(null) }, enabled = enabled) { Text(stringResource(R.string.desk_follow_choose_again)) }
        return
    }
    if (sent.entries.isEmpty()) Text(stringResource(R.string.desk_follow_none))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        sent.entries.forEach { source ->
            OutlinedCard({ select(source) }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(source.title, style = MaterialTheme.typography.titleSmall)
                    Text(requireNotNull(source.followUpEmail))
                }
            }
        }
    }
}

@Composable
private fun FollowUpCard(
    row: DeskFollowUp,
    accounts: List<DeskAccount>,
    enabled: Boolean,
    model: DeskViewModel,
    stop: () -> Unit,
) {
    var confirm by remember(row) { mutableStateOf(false) }
    val sender = accounts.firstOrNull { it.provider == row.provider && it.id == row.providerAccountId }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(row.expectedEmail, style = MaterialTheme.typography.titleMedium)
            Text(sender?.label ?: row.provider)
            Text(stringResource(followUpLabel(row.status)), color = MaterialTheme.colorScheme.primary)
            Text(deadline(row))
            row.checkedAt?.let { Text(stringResource(R.string.desk_follow_checked, deskTime(it))) }
            if (!confirm && sender != null) DeskMessageLink(sender, row.messageId, model, enabled)
            if (confirm) {
                Text(stringResource(R.string.desk_follow_stop_confirm))
                Button(stop, enabled = enabled) { Text(stringResource(R.string.desk_follow_stop)) }
                TextButton({ confirm = false }) { Text(stringResource(R.string.desk_cancel)) }
            } else {
                TextButton({ confirm = true }, enabled = enabled) { Text(stringResource(R.string.desk_follow_stop)) }
            }
        }
    }
}

private fun deadline(row: DeskFollowUp) =
    runCatching {
        val local = requireNotNull(mailDeadline(row.dueAt)).atZone(ZoneId.of(row.timeZone))
        local.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)) + " · " + row.timeZone
    }.getOrDefault(row.dueAt)

private fun followUpLabel(status: String) =
    when (status) {
        "waiting" -> R.string.desk_follow_waiting
        "due" -> R.string.desk_follow_due
        "reply" -> R.string.desk_follow_reply
        "expired" -> R.string.desk_follow_expired
        "check" -> R.string.desk_follow_check
        else -> R.string.desk_follow_unavailable
    }
