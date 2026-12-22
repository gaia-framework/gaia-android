package com.gaiaframework.gaia.feature.integrations.desk

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.DeskHome
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.LocalOpenToolSettings
import com.gaiaframework.gaia.feature.integrations.R

@Composable
internal fun DeskHomePanel(
    state: DeskState,
    model: DeskViewModel,
) {
    var section by rememberSaveable { mutableStateOf(DeskSection.MAIL) }
    val pages = remember(state.home) { state.home.pages() }
    val page = pages.getValue(section)
    key(section) {
        LazyColumn(contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { DeskSections(section, pages) { section = it } }
            if (section == DeskSection.MAIL) item { MailShortcuts(model, !state.busy) }
            summaries(page.pending, R.string.desk_pending, model)
            when (section) {
                DeskSection.PEOPLE -> {
                    item { PeopleHeader(state.home.contacts.isEmpty(), model) }
                    items(state.home.contacts) { contact -> PersonCard(contact, state.home, model) }
                }
                DeskSection.FILES -> item { FileActions(model) }
                DeskSection.MAIL -> if (page.empty && !state.busy) item { DeskGuidance(R.string.desk_empty) }
            }
            summaries(page.saved, section.savedLabel, model)
            summaries(page.recent, R.string.desk_recent, model)
        }
    }
}

@Composable
private fun DeskSections(
    section: DeskSection,
    pages: Map<DeskSection, DeskPage>,
    select: (DeskSection) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DeskSection.entries.forEach { tab ->
            val count = pages.getValue(tab).pending.size
            FilterChip(
                selected = section == tab,
                onClick = { select(tab) },
                label = { Text(stringResource(tab.label)) },
                trailingIcon =
                    if (count > 0) {
                        { AwaitingCount(count) }
                    } else {
                        null
                    },
            )
        }
    }
}

@Composable
private fun AwaitingCount(count: Int) {
    val label = pluralStringResource(R.plurals.desk_waiting_count, count, count)
    Text(count.toString(), Modifier.clearAndSetSemantics { contentDescription = label })
}

private fun LazyListScope.summaries(
    rows: List<DeskItem>,
    heading: Int,
    model: DeskViewModel,
) {
    if (rows.isEmpty()) return
    item { DeskSectionHeading(heading) }
    items(rows, key = { it.id }) { item -> DeskSummary(item) { model.load(item.id) } }
}

@Composable
private fun MailShortcuts(
    model: DeskViewModel,
    enabled: Boolean,
) {
    val ask = LocalDeskChat.current
    val tools = LocalOpenToolSettings.current
    val prompt = stringResource(R.string.desk_ask_prompt)
    DeskGuidance(R.string.desk_mail_hint)
    if (ask != null) {
        DeskGuidance(R.string.desk_ask_hint)
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button({ model.leaveForMail { ask(prompt) } }, enabled = enabled, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.desk_ask))
            }
            GaiaIconButton(
                label = stringResource(R.string.desk_tools),
                icon = Icons.Outlined.Tune,
                onClick = { model.leaveForMail(tools) },
                enabled = enabled,
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton({ model.follow(FollowAction.Refresh) }, enabled = enabled) {
            ShortcutLabel(Icons.Outlined.Schedule, stringResource(R.string.desk_follow))
        }
        TextButton({ model.briefing(BriefingAction.Refresh) }, enabled = enabled) {
            ShortcutLabel(Icons.Outlined.Inbox, stringResource(R.string.desk_briefings))
        }
    }
}

@Composable
private fun ShortcutLabel(
    icon: ImageVector,
    label: String,
) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
    Text(label, Modifier.padding(start = ButtonDefaults.IconSpacing))
}

@Composable
private fun PeopleHeader(
    empty: Boolean,
    model: DeskViewModel,
) {
    DeskGuidance(if (empty) R.string.desk_empty_people else R.string.desk_people_draft)
    TextButton({ model.edit(DeskEditor(newDeskInput("contact"))) }) { Text(stringResource(R.string.desk_new_contact)) }
}

@Composable
private fun PersonCard(
    entry: DeskEntry,
    home: DeskHome,
    model: DeskViewModel,
) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(entry.title, style = MaterialTheme.typography.titleMedium)
            val details = listOfNotNull(entry.alias, entry.relationship, entry.phone, entry.importantDate)
            if (details.isNotEmpty()) Text(details.joinToString(" · "))
            entry.addressOptions().forEach { option ->
                OutlinedButton(
                    onClick = { model.edit(DeskEditor(newDeskInput("draft")).select(option, Lookup.PERSON)) },
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Email, contentDescription = stringResource(R.string.desk_new_mail))
                    Text(option.email.orEmpty(), Modifier.weight(1f).padding(start = 8.dp))
                }
            }
            if (entry.version != null) {
                TextButton({
                    model.edit(DeskEditor(newDeskInput("contact")).select(entry, Lookup.RECORD, home))
                }) { Text(stringResource(R.string.desk_update_contact)) }
            }
        }
    }
}

@Composable
private fun DeskSummary(
    item: DeskItem,
    open: () -> Unit,
) {
    OutlinedCard(onClick = open, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.input.title, style = MaterialTheme.typography.titleMedium)
            val kind = deskKinds.label(item.input.kind)
            val status =
                when {
                    item.status == "pending" -> stringResource(R.string.desk_expires, deskTime(item.expiresAt))
                    item.input.kind == "send" && item.status == "completed" -> stringResource(R.string.desk_sent)
                    else -> stringResource(deskStatus(item.status))
                }
            Text(kind, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            item.input.to?.takeIf { it.isNotEmpty() }?.let { recipients ->
                Text(stringResource(R.string.desk_summary_to, recipients.joinToString(", ")), style = MaterialTheme.typography.bodyMedium)
            }
            val footer = if (item.status == "pending") status else status + " · " + deskTime(item.createdAt)
            Text(footer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FileActions(model: DeskViewModel) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fileOperations.forEach { kind ->
            OutlinedButton({ model.edit(DeskEditor(newDeskInput(kind))) }) { Text(deskKinds.label(kind)) }
        }
    }
}
