package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.model.Watcher
import com.gaiaframework.gaia.core.model.WatcherCheck
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun localTime(value: String): String =
    runCatching {
        DateTimeFormatter
            .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withZone(ZoneId.systemDefault())
            .format(Instant.parse(value))
    }.getOrDefault(value)

@Composable
fun WatchersScreen(
    model: WatchersViewModel,
    openRoute: (String) -> Unit,
    initialId: String? = null,
    checkId: String? = null,
) {
    if (initialId != null && checkId != null) {
        WatcherCheckScreen(initialId, checkId, model) { openRoute("watchers?watcher=$initialId") }
    } else {
        WatcherLibrary(model, openRoute, initialId)
    }
}

@Composable
private fun WatcherLibrary(
    model: WatchersViewModel,
    openRoute: (String) -> Unit,
    initialId: String?,
) {
    val state by model.state.collectAsStateWithLifecycle()
    WatcherEffects(initialId, model)
    var deleting by remember(initialId) { mutableStateOf<Watcher?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
        val wide = maxWidth >= 720.dp
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // A keyed lazy list otherwise anchors the old top row, hiding new watchers above it.
            key(state.creations) {
                WatcherList(state, model, Modifier.weight(1f))
            }
            val item = state.selected
            if (wide && item != null) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text(item.name.ifBlank { "Watcher details" }, style = MaterialTheme.typography.headlineSmall)
                    WatcherDetail(item, state, model, { deleting = item }, openRoute)
                }
            } else if (item != null && state.editor == null && deleting == null) {
                AlertDialog(
                    onDismissRequest = { model.select(null) },
                    title = { Text(item.name.ifBlank { "Watcher details" }) },
                    text = {
                        Column(
                            Modifier.verticalScroll(rememberScrollState()),
                        ) { WatcherDetail(item, state, model, { deleting = item }, openRoute) }
                    },
                    confirmButton = { TextButton(onClick = { model.select(null) }) { Text("Close") } },
                )
            }
        }
    }
    state.editor?.let { WatcherEditorDialog(it, state, model) }
    deleting?.let { WatcherDeleteDialog(it, model) { deleting = null } }
}

@Composable
private fun WatcherEffects(
    initialId: String?,
    model: WatchersViewModel,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(15000)
                model.refreshWhileVisible()
            }
        }
    }
    LaunchedEffect(model, initialId) {
        initialId?.let(model::openFromNotification)
    }
}

@Composable
private fun WatcherList(
    state: WatchersState,
    model: WatchersViewModel,
    modifier: Modifier,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    val visible = remember(state.items, search, status) { state.items.matchingWatchers(search, status) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Watchers", style = MaterialTheme.typography.headlineMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = { model.edit(null) }) { Text("New watcher") }
            WatcherStatusMenu(status) { status = it }
            TextButton(onClick = model::refresh) { Text("Refresh") }
        }
        LibrarySearch("Search watchers", search, { search = it })
        if (state.editor == null) state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!state.loading && visible.isEmpty() && state.error == null) {
            if (search.isBlank() && status.isEmpty()) {
                Text("No watchers yet")
            } else {
                Text("No matching watchers")
                TextButton(onClick = {
                    search = ""
                    status = ""
                }) { Text("Clear filters") }
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(visible, key = { it.id }) { item ->
                WatcherCard(item, isSelected = item.id == state.selected?.id) { model.select(item) }
            }
        }
    }
}

@Composable
private fun WatcherCard(
    item: Watcher,
    isSelected: Boolean,
    open: () -> Unit,
) {
    val colors =
        if (isSelected) {
            CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            CardDefaults.outlinedCardColors()
        }
    OutlinedCard(onClick = open, modifier = Modifier.fillMaxWidth().semantics { selected = isSelected }, colors = colors) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val title = item.name.ifBlank { item.instruction }
            Text(title, style = MaterialTheme.typography.titleMedium)
            LibraryStatus(watcherStatusLabel(item.status), error = item.status == "needs_attention")
            if (item.instruction.isNotBlank() && !title.equals(item.instruction, ignoreCase = true)) {
                Text(item.instruction, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (item.source.isNotBlank()) {
                Text(item.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item.nextCheckAt?.let { Text("Next check " + localTime(it), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun WatcherEditorDialog(
    draft: WatcherDraft,
    state: WatchersState,
    model: WatchersViewModel,
) {
    val focus = LocalFocusManager.current
    AlertDialog(
        onDismissRequest = { if (!state.busy) model.draft(null) },
        title = {
            Text(
                when {
                    state.watchingAgain -> "Watch again"
                    state.original != null -> "Edit watcher"
                    else -> "New watcher"
                },
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LaunchedEffect(draft.event) { model.loadSources(draft.event) }
                if (state.watchingAgain) {
                    Text("The new watcher starts with a quiet baseline. The original keeps its history.")
                } else if (state.original?.status == "completed") {
                    Text("Edits keep this watcher completed.")
                }
                WatcherFields(draft, state, model::draft)
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    focus.clearFocus()
                    model.save()
                },
                enabled = !state.busy,
            ) { Text(if (state.watchingAgain) "Create watcher" else "Save") }
        },
        dismissButton = { TextButton(onClick = { model.draft(null) }, enabled = !state.busy) { Text("Cancel") } },
    )
}

@Composable
private fun WatcherDeleteDialog(
    item: Watcher,
    model: WatchersViewModel,
    closeDelete: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { closeDelete() },
        title = { Text("Delete watcher?") },
        text = { Text("Delete “" + item.name + "” and its check history?") },
        confirmButton = {
            TextButton(onClick = {
                closeDelete()
                model.delete(item)
            }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { closeDelete() }) { Text("Keep watcher") } },
    )
}

@Composable
private fun WatcherDetail(
    item: Watcher,
    state: WatchersState,
    model: WatchersViewModel,
    delete: () -> Unit,
    openRoute: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(item.instruction, style = MaterialTheme.typography.titleMedium)
        LibraryStatus(watcherStatusLabel(item.status), error = item.status == "needs_attention")
        item.nextCheckAt?.let { Text("Next check " + localTime(it), style = MaterialTheme.typography.bodySmall) }
        Text(item.source, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        item.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        WatcherActions(item, state, model, delete, openRoute)
        WatcherHistory(item, state, model)
    }
}

@Composable
private fun WatcherHistory(
    item: Watcher,
    state: WatchersState,
    model: WatchersViewModel,
) {
    Text("Check history", style = MaterialTheme.typography.titleMedium)
    if (state.checking) LinearProgressIndicator()
    state.historyError?.let {
        Text(it, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { model.select(item) }) { Text("Retry history") }
    }
    if (!state.checking && state.historyError == null && state.checks.isEmpty()) Text("No checks recorded yet.")
    state.checks.forEach { WatcherReceipt(it) }
}

private fun outcomeLabel(value: String): String =
    when (value) {
        "notify" -> "Match found"
        "quiet" -> "Quiet check"
        "insufficient_evidence" -> "Not enough information"
        else -> value.replace('_', ' ').replaceFirstChar(Char::uppercase)
    }

@Composable
internal fun WatcherReceipt(check: WatcherCheck) {
    HorizontalDivider()
    Text(outcomeLabel(check.outcome), style = MaterialTheme.typography.titleSmall)
    Text(localTime(check.scheduledAt), style = MaterialTheme.typography.bodySmall)
    check.summary?.let { Text(it) }
    check.delivery?.let {
        val label =
            when (it) {
                "delivered" -> "Delivered"
                "dispatching" -> "Delivery in progress"
                else -> "Delivery " + it.replace('_', ' ')
            }
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val start = check.gapStartedAt
    val end = check.gapEndedAt
    if (start != null && end != null) {
        Text("Observation gap · " + localTime(start) + " – " + localTime(end))
    }
}

@Composable
private fun WatcherActions(
    item: Watcher,
    state: WatchersState,
    model: WatchersViewModel,
    delete: () -> Unit,
    openRoute: (String) -> Unit,
) {
    if (item.status == "completed" && item.kind != "device_rule") {
        Button(enabled = !state.busy, onClick = { model.edit(item, watchingAgain = true) }) { Text("Watch again") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !state.busy, onClick = {
            if (item.kind == "device_rule") openRoute("devices") else model.edit(item)
        }) { Text(if (item.kind == "device_rule") "Device rules" else "Edit") }
        if (item.status != "completed") {
            TextButton(enabled = !state.busy, onClick = { if (item.status == "active") model.pause(item) else model.resume(item) }) {
                Text(if (item.status == "active") "Pause" else "Resume")
            }
        }
        Box {
            var expanded by remember { mutableStateOf(false) }
            TextButton(enabled = !state.busy, onClick = { expanded = true }) { Text("More actions") }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(text = { Text("Delete watcher…") }, onClick = {
                    expanded = false
                    delete()
                })
            }
        }
    }
}

@Composable
private fun WatcherFields(
    draft: WatcherDraft,
    state: WatchersState,
    change: (WatcherDraft) -> Unit,
) {
    OutlinedTextField(draft.name, { change(draft.copy(name = it)) }, label = { Text("Name") }, singleLine = true)
    OutlinedTextField(draft.instruction, { change(draft.copy(instruction = it)) }, label = { Text("What should GAIA watch for?") })
    Text("Observation source", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!draft.event, {
            change(if (draft.event) draft.copy(event = false, source = "", arguments = "{}", seconds = "300") else draft)
        }, { Text("Tool") })
        FilterChip(draft.event, {
            change(if (!draft.event) draft.copy(event = true, source = "", stream = "", seconds = "") else draft)
        }, { Text("Device event") })
    }
    WatcherSourceFields(draft, state, change)
    OutlinedTextField(
        draft.seconds,
        { change(draft.copy(seconds = it)) },
        label = { Text("Interval in seconds") },
        enabled = draft.settings.cron.isBlank(),
        supportingText =
            when {
                draft.settings.cron.isNotBlank() -> ({ Text("Clear the calendar schedule in Match settings to use an interval.") })
                draft.event -> ({ Text("Leave empty to check each event.") })
                else -> null
            },
    )
    WatcherCheckbox("Keep watching after a match", draft.ongoing) { change(draft.copy(ongoing = it)) }
    AdvancedWatcherFields(draft.settings, state.original == null, state.watchingAgain) { change(draft.copy(settings = it)) }
}
