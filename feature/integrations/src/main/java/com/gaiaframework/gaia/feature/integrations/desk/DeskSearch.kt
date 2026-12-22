package com.gaiaframework.gaia.feature.integrations.desk

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.DeskHome
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.feature.integrations.R

@Composable
internal fun DeskSearch(
    editor: DeskEditor,
    home: DeskHome,
    model: DeskViewModel,
    accounts: List<DeskAccount>,
    busy: Boolean,
) {
    val lookup = requireNotNull(editor.search)
    if (lookup.account !in accounts) {
        Text(stringResource(R.string.desk_reselect_account), color = MaterialTheme.colorScheme.error)
        return
    }
    val selections = editor.input.ids.orEmpty()
    val multiSelect = lookup.purpose == Lookup.MESSAGES || lookup.purpose == Lookup.FILES
    val results = lookup.selectableEntries(editor.input.kind)
    val limit = if (lookup.purpose == Lookup.FILES) 2 else 10
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            SearchOptions(lookup, accounts, busy, model::search) { model.edit(editor.copy(search = it)) }
            SearchFeedback(lookup, multiSelect, selections.size, results.isEmpty())
        }
        items(results) { entry ->
            val selected = entry.id in selections
            val reason = entry.unavailableReason(lookup.purpose, editor.input).takeUnless { selected }
            val enabled = !busy && (!multiSelect || selected || selections.size < limit) && reason == null
            SearchResult(entry, selected, enabled, reason) { model.edit(editor.select(entry, lookup.purpose, home)) }
        }
        if (multiSelect) item { Button(model::back, enabled = !busy) { Text(stringResource(R.string.desk_done)) } }
    }
}

@Composable
private fun SearchFeedback(
    lookup: DeskLookup,
    multiSelect: Boolean,
    selected: Int,
    empty: Boolean,
) {
    if (multiSelect) Text(pluralStringResource(R.plurals.desk_count, selected, selected))
    if (lookup.results?.partial == true) Text(stringResource(R.string.desk_partial))
    if (lookup.results != null && empty) Text(stringResource(R.string.desk_none))
}

private fun DeskLookup.selectableEntries(action: String): List<DeskEntry> {
    val entries = results?.entries.orEmpty()
    if (purpose == Lookup.PERSON || purpose == Lookup.ALIAS) {
        return entries.filterNot { it.version.isNullOrBlank() }.flatMap { it.addressOptions() }
    }
    return entries.filter { it.selectable(purpose, action, account.provider) }
}

internal fun DeskEntry.unavailableReason(
    purpose: Lookup,
    input: DeskInput,
): Int? =
    when {
        purpose == Lookup.REPLY && (canReply == false || mailState == "draft" || !selectablePerson) -> R.string.desk_no_reply
        purpose != Lookup.MESSAGES || !input.mailBlocked(mailState) -> null
        mailState == "draft" -> R.string.desk_no_drafts
        else -> R.string.desk_already_marked
    }

private fun DeskEntry.selectable(
    purpose: Lookup,
    action: String,
    provider: String,
): Boolean =
    when (purpose) {
        Lookup.FOLDER -> kind == "folder"
        Lookup.DESTINATION -> kind in setOf("folder", "label")
        Lookup.FILE -> validSource(action)
        Lookup.FILES -> isComparable(provider)
        Lookup.PERSON, Lookup.ALIAS -> selectablePerson
        Lookup.RECORD -> version != null
        Lookup.REPLY -> hasReplySource
        Lookup.MESSAGES -> kind == "mail"
    }

private val DeskEntry.hasReplySource get() = kind == "mail" && selectablePerson
private val DeskEntry.selectablePerson get() = !email.isNullOrBlank() && !version.isNullOrBlank()

private fun DeskEntry.validSource(action: String) =
    !version.isNullOrBlank() && (kind == "googleDoc" || (kind == "file" && action != "edit"))

private fun DeskEntry.isComparable(provider: String) =
    (provider == "google" && kind == "googleDoc") || (provider == "local" && kind == "document")

@Composable
private fun SearchOptions(
    lookup: DeskLookup,
    accounts: List<DeskAccount>,
    busy: Boolean,
    search: () -> Unit,
    change: (DeskLookup) -> Unit,
) {
    if (lookup.purpose == Lookup.PERSON || lookup.purpose == Lookup.ALIAS) {
        val choices = accounts.filter { it.canReadContacts && (it.provider != "local" || lookup.purpose == Lookup.PERSON) }
        DeskAccountPicker(choices, lookup.account, !busy) { change(DeskLookup(lookup.purpose, it)) }
    } else {
        Text(lookup.account.label, style = MaterialTheme.typography.titleMedium)
    }
    if (lookup.purpose == Lookup.FILES) Text(stringResource(R.string.desk_choose_two))
    val pathSearch = lookup.account.provider == "microsoft" && lookup.purpose.source == "files"
    OutlinedTextField(
        value = lookup.query,
        supportingText = { Text(stringResource(if (pathSearch) R.string.desk_drive_path else R.string.desk_intro_search)) },
        onValueChange = { change(lookup.copy(query = it.take(200), results = null)) },
        singleLine = true,
        enabled = !busy,
        label = { Text(stringResource(R.string.desk_lookup_queries)) },
        modifier = Modifier.fillMaxWidth(),
    )
    TextButton(search, enabled = !busy) { Text(stringResource(R.string.desk_find)) }
}

@Composable
internal fun DeskAccountPicker(
    options: List<DeskAccount>,
    current: DeskAccount?,
    enabled: Boolean,
    onSelect: (DeskAccount) -> Unit,
) {
    Text(stringResource(R.string.desk_provider), style = MaterialTheme.typography.labelLarge)
    if (options.isEmpty()) Text(stringResource(R.string.desk_need_access))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { account ->
            FilterChip(
                selected = current == account,
                onClick = { if (current != account) onSelect(account) },
                label = { Text(account.label) },
                enabled = enabled,
            )
        }
    }
}

@Composable
private fun SearchResult(
    entry: DeskEntry,
    selected: Boolean,
    enabled: Boolean,
    reason: Int?,
    choose: () -> Unit,
) {
    OutlinedCard(
        onClick = choose,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(entry.title, style = MaterialTheme.typography.titleMedium)
            if (entry.detail.isNotBlank()) Text(entry.detail)
            entry.email?.takeIf { it != entry.title }?.let { Text(it) }
            Text(
                stringResource(reason ?: if (selected) R.string.desk_remove else R.string.desk_choose),
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}
