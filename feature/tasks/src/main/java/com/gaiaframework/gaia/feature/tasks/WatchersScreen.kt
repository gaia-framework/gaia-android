package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
) {
    val state by model.state.collectAsStateWithLifecycle()
    WatcherEffects(initialId, state, model)
    var deleting by remember { mutableStateOf<Watcher?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
        val wide = maxWidth >= 720.dp
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            WatcherList(state, model, Modifier.weight(1f))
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
    state: WatchersState,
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
    var opened by remember(initialId) { mutableStateOf(false) }
    LaunchedEffect(initialId, state.items) {
        if (!opened && initialId != null) {
            state.items.find { it.id == initialId }?.let {
                opened = true
                model.select(it)
            }
        }
    }
}

@Composable
private fun WatcherList(
    state: WatchersState,
    model: WatchersViewModel,
    modifier: Modifier,
) {
    var search by remember { mutableStateOf("") }
    val visible =
        state.items.filter {
            listOf(it.name, it.instruction, it.source).any { field -> field.contains(search, true) }
        }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Watchers", style = MaterialTheme.typography.headlineMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { model.edit(null) }) { Text("New watcher") }
            TextButton(onClick = model::refresh) { Text("Refresh") }
        }
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text("Search watchers") }, singleLine = true)
        if (state.editor == null) state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!state.loading && visible.isEmpty() && state.error == null) {
            Text(if (search.isBlank()) "No watchers yet" else "No matching watchers")
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(visible, key = { it.id }) { item ->
                WatcherCard(item) { model.select(item) }
            }
        }
    }
}

@Composable
private fun WatcherCard(
    item: Watcher,
    open: () -> Unit,
) {
    OutlinedCard(onClick = open, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.name.ifBlank { item.instruction }, style = MaterialTheme.typography.titleMedium)
            Text(
                item.status.replace('_', ' ').replaceFirstChar(Char::uppercase),
                color = MaterialTheme.colorScheme.primary,
            )
            Text(item.source, style = MaterialTheme.typography.bodyMedium)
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
            TextButton(onClick = model::save, enabled = !state.busy) { Text(if (state.watchingAgain) "Create watcher" else "Save") }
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
        Text(item.source)
        item.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        WatcherActions(item, state, model, delete, openRoute)
        Text("Check history", style = MaterialTheme.typography.titleMedium)
        if (state.checking) LinearProgressIndicator()
        if (!state.checking && state.checks.isEmpty()) Text("No checks recorded yet.")
        state.checks.forEach { WatcherReceipt(it) }
    }
}

@Composable
private fun WatcherReceipt(check: WatcherCheck) {
    HorizontalDivider()
    Text(check.outcome.replace('_', ' ').replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.labelLarge)
    Text(localTime(check.scheduledAt), style = MaterialTheme.typography.bodySmall)
    check.summary?.let { Text(it) }
    check.delivery?.let { Text("Delivery · " + it) }
    if (check.gapStartedAt != null && check.gapEndedAt != null) {
        Text("Observation gap · " + localTime(check.gapStartedAt!!) + " – " + localTime(check.gapEndedAt!!))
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
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !state.busy, onClick = {
            if (item.kind == "device_rule") openRoute("devices") else model.edit(item)
        }) { Text(if (item.kind == "device_rule") "Device rules" else "Edit") }
        if (item.status != "completed") {
            TextButton(enabled = !state.busy, onClick = { if (item.status == "active") model.pause(item) else model.resume(item) }) {
                Text(if (item.status == "active") "Pause" else "Resume")
            }
        }
        TextButton(enabled = !state.busy, onClick = delete) { Text("Delete") }
    }
}

@Composable
private fun WatcherFields(
    draft: WatcherDraft,
    state: WatchersState,
    change: (WatcherDraft) -> Unit,
) {
    OutlinedTextField(draft.name, { change(draft.copy(name = it)) }, label = { Text("Name") })
    OutlinedTextField(draft.instruction, { change(draft.copy(instruction = it)) }, label = { Text("What should GAIA watch for?") })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        supportingText = if (draft.event) ({ Text("Leave empty to check each event.") }) else null,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(draft.ongoing, { change(draft.copy(ongoing = it)) })
        Text("Keep watching after a match")
    }
    AdvancedWatcherFields(draft.settings, state.original == null, state.watchingAgain) { change(draft.copy(settings = it)) }
}
