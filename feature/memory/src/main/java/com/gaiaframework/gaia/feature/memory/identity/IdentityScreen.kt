package com.gaiaframework.gaia.feature.memory.identity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.model.IdentityEntry
import com.gaiaframework.gaia.core.model.IdentityMode
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker

@Composable
fun IdentityScreen(
    assistantId: String?,
    fallbackName: String,
    model: IdentityViewModel,
    initialProjectId: String? = null,
    openChat: (String, String) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val name = state.assistantName ?: fallbackName
    LaunchedEffect(model, assistantId, initialProjectId) { model.open(assistantId, initialProjectId) }
    RefreshOnResume(state, model)
    var tab by rememberSaveable(assistantId) { mutableIntStateOf(0) }
    var reset by remember { mutableStateOf(false) }
    val listState = rememberLazyGridState()
    ChangesEffect(tab, state, model)
    state.detail?.let { entry ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 840.dp).fillMaxSize().testTag("identity-detail")) { IdentityDetail(entry, state, model, openChat) }
        }
        return
    }
    IdentityGrid(tab, listState) { expanded ->
        full { IdentityHeader(name) }
        full { IdentityTabs(tab) { tab = it } }
        identityRequestStatus(state, model)
        state.settings?.let {
            full { Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) { IdentityScope(state, tab == 1, model) } }
            when (tab) {
                0 -> identityOverview(state, model, expanded)
                1 -> identityJournal(state, model, reset = { reset = true })
                else -> profileChanges(state, model)
            }
        }
    }
    if (reset) {
        IdentityRemovalDialog(null, state, model, { reset = false }) {
            reset = false
            model.reset()
        }
    }
}

@Composable
private fun RefreshOnResume(
    state: IdentityUiState,
    model: IdentityViewModel,
) {
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        if (state.settings != null && state.detail == null) model.refresh()
    }
}

@Composable
private fun ChangesEffect(
    tab: Int,
    state: IdentityUiState,
    model: IdentityViewModel,
) {
    LaunchedEffect(tab, state.filter.projectId, state.settings != null) {
        if (tab == 2 && state.settings != null) model.loadChanges()
    }
}

private fun LazyGridScope.identityRequestStatus(
    state: IdentityUiState,
    model: IdentityViewModel,
) {
    if (state.busy) full { LinearProgressIndicator(Modifier.fillMaxWidth()) }
    if (state.error) {
        full {
            Text("Could not load or save this identity. Refresh to get the latest version.")
            TextButton(onClick = model::refresh, enabled = !state.busy) { Text("Refresh") }
        }
    }
}

private fun LazyGridScope.identityOverview(
    state: IdentityUiState,
    model: IdentityViewModel,
    expanded: Boolean,
) {
    if (expanded) {
        full {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1.15f), verticalArrangement = Arrangement.spacedBy(12.dp)) { IdentityProfile(state, model) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { OverviewControls(state, model) }
            }
        }
    } else {
        full { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { IdentityProfile(state, model) } }
        full { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { OverviewControls(state, model) } }
    }
}

@Composable
private fun IdentityProfile(
    state: IdentityUiState,
    model: IdentityViewModel,
) {
    Text("Current tendencies", style = MaterialTheme.typography.titleLarge)
    if (state.profile.isEmpty()) Text("No tendencies in this profile yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    state.profile.forEach { entry -> IdentityCard(entry, state) { model.inspect(it.id) } }
    val personal = state.filter.projectId == null || state.filter.projectId == "personal"
    Text(if (personal) "Latest Personal reflection" else "Latest project reflection", style = MaterialTheme.typography.titleLarge)
    val latest = state.latestReflection
    if (latest == null) {
        Text("No reflection recorded in this destination yet.")
    } else {
        IdentityCard(latest, state) { model.inspect(it.id) }
    }
}

@Composable
private fun OverviewControls(
    state: IdentityUiState,
    model: IdentityViewModel,
) {
    Text("Identity settings", style = MaterialTheme.typography.titleLarge)
    IdentityControls(state, model)
    Text("Authored personality", style = MaterialTheme.typography.titleMedium)
    Text(
        if (state.assistantId == null) {
            "The deployment defines GAIA’s starting personality."
        } else {
            "Use the Assistant editor to change the starting personality."
        },
    )
}

private fun LazyGridScope.identityJournal(
    state: IdentityUiState,
    model: IdentityViewModel,
    reset: () -> Unit,
) {
    if (state.shared) full { Text("Lesson shared with GAIA in its original destination.") }
    full { Column(Modifier.widthIn(max = 680.dp).fillMaxWidth()) { JournalFilters(state, model) } }
    if (state.journal.isEmpty()) full { Text("No entries match this view.") }
    items(state.journal, key = IdentityEntry::id) { entry -> IdentityCard(entry, state) { model.inspect(it.id) } }
    if (state.nextCursor != null) full { OutlinedButton(model::more, enabled = !state.busy) { Text("Load older entries") } }
    full {
        TextButton(onClick = reset, enabled = !state.busy) {
            Text("Reset entire journal", color = MaterialTheme.colorScheme.error)
        }
    }
}

private fun LazyGridScope.profileChanges(
    state: IdentityUiState,
    model: IdentityViewModel,
) {
    if (state.changesLoading) full { LinearProgressIndicator(Modifier.fillMaxWidth()) }
    if (state.changesError) {
        full {
            Text("Could not load profile changes.")
            TextButton(onClick = { model.loadChanges() }) { Text("Retry") }
        }
    }
    if (state.changes.isEmpty() && !state.changesError && !state.changesLoading) {
        full { Text("No profile changes in this destination yet.") }
    }
    items(state.changes) { entry ->
        ProfileChangeEntry(entry, model)
    }
    if (state.changesCursor != null) {
        full {
            OutlinedButton(
                onClick = { model.loadChanges(older = true) },
                enabled = !state.changesLoading,
            ) { Text("Load older changes") }
        }
    }
}

@Composable
private fun ProfileChangeEntry(
    entry: IdentityEntry,
    model: IdentityViewModel,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val status = if (entry.retired) "Withdrew tendency" else "Updated tendency"
        Text(status + " · " + identityDate(entry.recordedAt), style = MaterialTheme.typography.labelLarge)
        entry.previousContent?.let { Text("Before · $it") }
        Text((if (entry.retired) "Withdrawn" else "After") + " · " + entry.content)
        entry.causeEntryId?.let { id -> TextButton(onClick = { model.inspect(id) }) { Text("View supporting entry") } }
        Text(entry.evidence, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun IdentityScope(
    state: IdentityUiState,
    journal: Boolean,
    model: IdentityViewModel,
) {
    val choices =
        buildList {
            add(GaiaChoice("", if (journal) "All destinations" else "General profile"))
            if (journal) add(GaiaChoice("personal", "Personal"))
            addAll(state.projects.map { GaiaChoice(it.id, it.name) })
        }
    GaiaChoicePicker(
        "Destination",
        state.filter.projectId
            .takeUnless { !journal && it == "personal" }
            .orEmpty(),
        choices,
        enabled = !state.busy,
    ) { model.filter(state.filter.copy(projectId = it.ifBlank { null })) }
}

@Composable
private fun IdentityControls(
    state: IdentityUiState,
    model: IdentityViewModel,
) {
    val settings = state.settings ?: return
    val choices =
        buildList {
            add(GaiaChoice("OFF", "Off", "Keep the journal available for review."))
            add(GaiaChoice("USE", "Recall only", "Recall entries and pause new learning."))
            add(GaiaChoice("LEARN", "Recall and form new memories"))
        }
    GaiaChoicePicker("Adaptive identity", settings.mode.name, choices, enabled = settings.available && !state.busy) {
        model.mode(IdentityMode.valueOf(it))
    }
    if (!settings.available && settings.mode != IdentityMode.OFF) {
        Text("Adaptive identity is unavailable. You can still turn off your saved choice.")
        TextButton(onClick = { model.mode(IdentityMode.OFF) }, enabled = !state.busy) { Text("Turn off adaptive identity") }
    }
    if (settings.conversationLearningEnabled == false) Text("Learning from conversations is paused in Memory settings.")
    if (settings.historyEnabled == false) Text("Turn on chat history to allow background reflection.")
    if (settings.reflectionConfigured == false) Text("The server has no reflection model configured.")
    WorkerStatus(state, model)
    if (settings.shadow) Text("The server is evaluating reflections without saving new entries.")
    Text("Voice can contribute when the call provides finalized caller speech. Fresh chats and calls never contribute.")
    IdentityVoiceSupport(settings.voiceRoutes)
    ReflectionStatus(state, model)
}

@Composable
private fun WorkerStatus(
    state: IdentityUiState,
    model: IdentityViewModel,
) {
    val settings = state.settings ?: return
    Text("Reflection worker · " + (settings.worker?.status ?: "status unknown"))
    Text(settings.worker?.lastSeenAt?.let { "Last heartbeat · " + identityDate(it) } ?: "No heartbeat reported.")
    settings.worker?.let { worker ->
        Text(worker.oldestPendingAgeMs?.let { "Oldest pending work · ${it / 60_000} min." } ?: "No pending work reported.")
    }
    TextButton(onClick = model::refresh, enabled = !state.busy) { Text("Refresh worker status") }
}

@Composable
private fun ReflectionStatus(
    state: IdentityUiState,
    model: IdentityViewModel,
) {
    val settings = state.settings ?: return
    when {
        !settings.available -> Text("Adaptive identity is unavailable on this server.")
        !settings.learningAvailable -> Text("Background reflection is unavailable. Check your memory settings and server configuration.")
        settings.mode == IdentityMode.LEARN -> {
            val destination = state.projects.firstOrNull { it.id == state.filter.projectId }?.name ?: "Personal"
            TextButton(onClick = model::reflect, enabled = !state.busy) { Text("Reflect now · $destination") }
            state.queued?.let { Text(if (it == 0) "No pending experiences." else "Prioritized $it pending experiences.") }
        }
    }
}

@Composable
private fun JournalFilters(
    state: IdentityUiState,
    model: IdentityViewModel,
) {
    var query by remember(state.filter.query) { mutableStateOf(state.filter.query) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Search journal") }, singleLine = true)
        TextButton(onClick = { model.filter(state.filter.copy(query = query)) }, enabled = !state.busy) { Text("Search") }
        IdentityJournalFilters(state.filter, !state.busy, model::filter)
    }
}

@Composable
private fun IdentityCard(
    entry: IdentityEntry,
    state: IdentityUiState,
    inspect: (IdentityEntry) -> Unit,
) {
    Card(onClick = { inspect(entry) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().testTag("identity-card-${entry.id}")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val destination = state.destinationName(entry.projectId)
            val status =
                listOfNotNull(entry.kind.label(), destination, "Pinned".takeIf { entry.pinned }, "Retired".takeIf { entry.retired })
            Text(status.joinToString(" · "), style = MaterialTheme.typography.labelLarge)
            Text(entry.content, style = MaterialTheme.typography.bodyLarge)
            val author =
                when (entry.author) {
                    "owner" -> "Owner edit"
                    "shared" -> "Shared lesson"
                    else -> "Identity journal"
                }
            Text(author + " · Experienced " + identityDate(entry.occurredAt), style = MaterialTheme.typography.bodySmall)
            Text("Recorded " + identityDate(entry.recordedAt), style = MaterialTheme.typography.bodySmall)
        }
    }
}
