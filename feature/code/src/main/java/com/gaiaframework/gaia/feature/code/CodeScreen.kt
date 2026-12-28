package com.gaiaframework.gaia.feature.code

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.SessionGroup
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.feature.code.connection.PairDevice
import com.gaiaframework.gaia.feature.code.projects.AutomationDialogs
import com.gaiaframework.gaia.feature.code.projects.Organize
import com.gaiaframework.gaia.feature.code.projects.ProjectBar
import com.gaiaframework.gaia.feature.code.session.SessionDetail
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private const val POLL_MILLIS = 3_000L
private const val REVIEW_POLL_MILLIS = 15_000L

@Composable
fun CodeEntry(
    model: CodeViewModel,
    content: @Composable (Boolean) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.discover() }
    }
    content(state.enabled)
}

@Composable
fun CodeScreen(
    model: CodeViewModel,
    requestedSession: String? = null,
    requestGeneration: Long = 0,
) {
    val state by model.state.collectAsStateWithLifecycle()
    ObserveCode(model, state, requestedSession, requestGeneration)
    val inspecting = state.detail != null || state.viewingNew
    BackHandler(inspecting && !state.locked) { model.back() }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (inspecting) {
                IconButton(onClick = { model.back() }, enabled = !state.locked) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "All sessions")
                }
            }
            GaiaHeading("Code preview", Modifier.weight(1f))
            if (state.canPair && !inspecting) PairDevice(model, enabled = !state.locked)
            IconButton(onClick = { model.refresh() }, enabled = !state.locked) {
                Icon(Icons.Outlined.Refresh, "Refresh sessions")
            }
        }
        Status(state, model)
        AutomationDialogs(state, model)
        if (state.enabled) {
            SessionWorkspace(state, model, inspecting)
        } else if (state.permissions != null) {
            Text("Code isn’t available for this account or server.")
        }
    }
}

@Composable
private fun SessionWorkspace(
    state: CodeState,
    model: CodeViewModel,
    inspecting: Boolean,
) {
    val navigationState = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = maxWidth >= 800.dp
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (!inspecting || split) {
                Column(Modifier.weight(1f)) {
                    SessionList(state, model, navigationState)
                }
            }
            if (inspecting) {
                Column(Modifier.weight(2f)) {
                    key(state.detail?.id) { SessionDetail(state, model) }
                }
            }
        }
    }
}

@Composable
private fun SessionList(
    state: CodeState,
    model: CodeViewModel,
    listState: LazyListState,
) {
    val browser = state.browser
    val catalog = state.projects
    val canArchive = state.permissions?.archive == true && catalog != null
    val active = catalog?.projects?.find { it.id == browser.projectId }
    val filtered =
        remember(browser, state.sessions, catalog, canArchive) {
            browser.groups(state.sessions, catalog, canArchive)
        }
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 96.dp),
    ) {
        newTaskActions(state, model)
        if (state.sessions.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = browser.query,
                    onValueChange = { model.browser = browser.copy(query = it) },
                    label = { Text("Search sessions") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }
        }
        if (catalog != null) item { ProjectBar(catalog, active, model, !state.locked) { model.browser = browser.copy(projectId = it) } }
        if (canArchive) {
            item {
                FilterChip(browser.archived, { model.browser = browser.copy(archived = !browser.archived) }, label = { Text("Archived") })
            }
        }
        if (!state.busy && filtered.isEmpty()) {
            item { Text(state.emptyLabel) }
        }
        groupedSessions(filtered, state, model)
    }
}

private fun LazyListScope.newTaskActions(
    state: CodeState,
    model: CodeViewModel,
) {
    if (!state.creating && state.permissions?.routines != true) return
    item {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.creating) {
                Button(onClick = model::compose, enabled = !state.locked && !state.viewingNew) {
                    Icon(Icons.Outlined.Add, null)
                    Text("New task", Modifier.padding(start = 6.dp))
                }
            }
            if (state.permissions?.routines == true) {
                FilledTonalButton({ model.catalog(true) }, enabled = !state.locked && state.draft.isBlank()) { Text("Routines") }
            }
        }
    }
}

private fun LazyListScope.groupedSessions(
    filtered: List<SessionGroup>,
    state: CodeState,
    model: CodeViewModel,
) {
    val catalog = state.projects
    filtered.forEach { (title, group, pinned) ->
        if (catalog != null) item { Metadata((if (pinned) "Pinned project · " else "") + title + " · " + group.size) }
        items(group, key = { it.id }) { session ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.weight(1f),
                ) { SessionRow(session, session.id == state.detail?.id, !state.locked) { model.open(session.id) } }
                if (catalog != null) Organize(catalog, session, state.permissions?.archive == true, model, !state.locked)
            }
        }
    }
}

@Composable
private fun SessionRow(
    session: CodeSession,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    GaiaCard(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(session.repository, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                StateLabel(session)
            }
            Text(
                session.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Metadata("${session.branch} · ${session.host}")
        }
    }
}

@Composable
internal fun StateLabel(session: CodeSession) {
    val color =
        when (session.state) {
            "failed", "blocked" -> MaterialTheme.colorScheme.error
            "review" -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    val label =
        when {
            session.state == "review" -> "Ready for review"
            session.active || session.resumable || session.state == "blocked" -> session.state.replaceFirstChar(Char::titlecase)
            else -> "Read only"
        }
    Text(label, style = MaterialTheme.typography.labelLarge, color = color)
}

@Composable
internal fun Metadata(value: String) {
    Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Status(
    state: CodeState,
    model: CodeViewModel,
) {
    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(4.dp)) {
        if (state.busy || state.permissions == null && state.error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (state.detail != null) CheckoutNotice(state.checkout)
    if (state.reconnecting && state.error == null) {
        Text("Reconnecting… Showing the last update.", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    state.error?.let {
        Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
    }
    if (state.uncertain != null) {
        Row {
            FilledTonalButton(onClick = model::retry, enabled = !state.busy) { Text("Retry request") }
            TextButton(onClick = { model.back(checkUncertain = true) }, enabled = !state.busy) { Text("Check sessions") }
        }
    }
}

@Composable private fun CheckoutNotice(checkout: Checkout) {
    val message =
        when (checkout) {
            Checkout.CURRENT -> return
            Checkout.CHANGED -> "Files changed since this review. Rerun checks to review the latest changes."
            Checkout.OFFLINE -> "Local Agent offline. Reconnect it to verify the saved review."
            Checkout.UNVERIFIED -> "Waiting for the Local Agent to verify this review."
        }
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun ObserveCode(
    model: CodeViewModel,
    state: CodeState,
    requested: String?,
    generation: Long,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Restore only an opaque selection. Fetch fresh permissions and membership before showing content.
    var selection by rememberSaveable(requested, generation) { mutableStateOf(requested) }
    LaunchedEffect(model, lifecycle, requested, generation) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val target = selection
            if (target == null) {
                model.enter()
            } else {
                model.state.first { !it.busy }
                model.refresh(requested = target)
            }
            model.state.collect { current ->
                if (!current.busy && current.permissions != null) selection = current.detail?.id
            }
        }
    }
    LaunchedEffect(model, lifecycle, state.detail?.id, state.detail?.active, state.pollable) {
        if (!state.pollable) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(if (state.detail?.active == true) POLL_MILLIS else REVIEW_POLL_MILLIS)
                model.poll()
            }
        }
    }
}
