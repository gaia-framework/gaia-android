package com.gaiaframework.gaia.feature.integrations.desk

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Schedule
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.DeskHome
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.feature.integrations.R

@Composable
internal fun DeskHomePanel(
    state: DeskState,
    model: DeskViewModel,
) {
    var section by rememberSaveable { mutableIntStateOf(R.string.desk_list) }
    val pending = state.home.items.filter { it.status == "pending" }
    val history = state.home.items - pending.toSet()
    LazyColumn(contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            DeskGuidance(R.string.desk_subtitle)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.desk_list, R.string.desk_tab_new, R.string.desk_people).forEach { id ->
                    FilterChip(selected = section == id, onClick = { section = id }, label = { Text(stringResource(id)) })
                }
            }
        }
        when (section) {
            R.string.desk_tab_new -> item { DeskCreate(model) }
            R.string.desk_people -> {
                item { PeopleHeader(state.home.contacts.isEmpty(), model) }
                items(state.home.contacts) { contact -> PersonCard(contact, state.home, model) }
            }
            else -> {
                item { MailShortcuts(model, !state.busy) }
                if (state.home.items.isEmpty() && !state.busy) item { Text(stringResource(R.string.desk_empty)) }
                if (pending.isNotEmpty()) item { DeskSectionHeading(R.string.desk_pending) }
                items(pending) { item -> DeskSummary(item) { model.load(item.id) } }
                if (history.isNotEmpty()) item { DeskSectionHeading(R.string.desk_recent) }
                items(history) { item -> DeskSummary(item) { model.load(item.id) } }
            }
        }
    }
}

@Composable
private fun MailShortcuts(
    model: DeskViewModel,
    enabled: Boolean,
) {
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
            Text(deskKinds.label(item.input.kind) + " · " + stringResource(deskStatus(item.status)))
            Text(deskTime(item.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DeskCreate(model: DeskViewModel) {
    val categories =
        mapOf(
            R.string.desk_contacts to listOf("contact"),
            R.string.desk_mail to listOf("draft", "send", "organize", "summary"),
            R.string.desk_files to listOf("document", "folder", "edit", "compare", "rename", "copy", "move"),
        )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DeskGuidance(R.string.desk_scope)
        categories.forEach { (label, kinds) ->
            DeskSectionHeading(label)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                kinds.forEach { kind ->
                    OutlinedButton({ model.edit(DeskEditor(newDeskInput(kind))) }) { Text(deskKinds.label(kind)) }
                }
            }
        }
    }
}
