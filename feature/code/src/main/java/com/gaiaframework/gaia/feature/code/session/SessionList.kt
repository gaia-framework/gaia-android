package com.gaiaframework.gaia.feature.code.session

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Pending
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.SessionGroup
import com.gaiaframework.code.needsAttention
import com.gaiaframework.code.rawAttention
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.ui.codeTaskText
import com.gaiaframework.gaia.feature.code.CodeState
import com.gaiaframework.gaia.feature.code.CodeViewModel
import com.gaiaframework.gaia.feature.code.TaskOverview
import com.gaiaframework.gaia.feature.code.TaskStatus
import com.gaiaframework.gaia.feature.code.projects.Organize
import com.gaiaframework.gaia.feature.code.projects.ProjectBar

@Composable
internal fun SessionList(
    state: CodeState,
    model: CodeViewModel,
    listState: LazyListState,
    manageGithub: (() -> Unit)?,
) {
    val overview = remember(state.browser, state.sessions, state.projects, state.status, state.permissions) { TaskOverview(state) }
    val filtered = overview.visible
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        newTaskActions(state, model)
        if (overview.waiting) {
            item {
                Text("Checking archive status…")
                if (!state.busy) TextButton({ model.refresh() }) { Text("Retry loading sessions") }
            }
            return@LazyColumn
        }
        if (state.permissions?.targets?.isEmpty() == true && manageGithub != null) {
            item { RepositorySetup(!state.locked, manageGithub) }
        }
        filterControls(state, model, overview)
        if (!state.busy && filtered.isEmpty()) item { EmptySessions(state, model) }
        groupedSessions(filtered, state, model)
    }
}

@Composable
private fun SessionSearch(
    browser: SessionBrowser,
    select: (SessionBrowser) -> Unit,
) {
    OutlinedTextField(
        value = browser.query,
        onValueChange = { select(browser.copy(query = it)) },
        label = { Text("Search sessions") },
        shape = MaterialTheme.shapes.medium,
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = {
            if (browser.query.isNotEmpty()) {
                IconButton(onClick = { select(browser.copy(query = "")) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, "Clear search")
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
}

@Composable
private fun RepositorySetup(
    enabled: Boolean,
    manageGithub: () -> Unit,
) {
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.FolderOpen, null, tint = MaterialTheme.colorScheme.primary)
                Text("No repositories available", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            }
            Text("Check your linked GitHub installation or ask for a Code workspace.", style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(manageGithub, modifier = Modifier.heightIn(min = 48.dp), enabled = enabled) { Text("Manage GitHub") }
        }
    }
}

@Composable
private fun EmptySessions(
    state: CodeState,
    model: CodeViewModel,
) {
    if (state.sessions.isEmpty() && state.permissions?.targets?.isEmpty() == true) return
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(state.emptyLabel, style = MaterialTheme.typography.titleMedium)
        if (state.sessions.isNotEmpty()) {
            TextButton({
                model.browser = SessionBrowser()
                model.filter(TaskStatus.ALL)
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Clear filters") }
        } else if (state.creating) {
            Text(
                "Start a task here or delegate one from a personal chat.",
                Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun LazyListScope.newTaskActions(
    state: CodeState,
    model: CodeViewModel,
) {
    if (!state.creating && state.permissions?.routines != true) return
    item {
        val focus = LocalFocusManager.current
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.creating) {
                Button(
                    onClick = {
                        focus.clearFocus()
                        model.compose()
                    },
                    enabled = !state.locked && !state.viewingNew,
                ) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Text("New task", Modifier.padding(start = 6.dp))
                }
            }
            if (state.permissions?.routines == true) {
                FilledTonalButton({ model.catalog(true) }, enabled = !state.locked && state.draft.isBlank()) {
                    Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp))
                    Text("Routines", Modifier.padding(start = 6.dp))
                }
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
        item {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) { heading() },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (pinned) Icon(Icons.Outlined.PushPin, "Pinned project", Modifier.size(16.dp))
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(group.size.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(group, key = { it.id }) { session ->
            val focus = LocalFocusManager.current
            SessionRow(
                session,
                state,
                onClick = {
                    focus.clearFocus()
                    model.open(session.id)
                },
            ) {
                if (catalog != null) Organize(catalog, session, state.permissions, model, !state.locked)
            }
        }
    }
}

@Composable
private fun SessionRow(
    session: CodeSession,
    state: CodeState,
    onClick: () -> Unit,
    actions: @Composable () -> Unit,
) {
    val isCurrent = session.id == state.detail?.id
    val enabled = !state.locked
    val colors = MaterialTheme.colorScheme
    GaiaCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics {
                    selected = isCurrent
                }.clickable(enabled = enabled, role = Role.Button, onClickLabel = "Open task", onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = if (isCurrent) colors.secondaryContainer else colors.surfaceContainerLow),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    codeTaskText(session.title),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (session.chatOnly) "Chat · No repository" else "${session.repository} · ${session.host}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    StateLabel(session, session.needsAttention(state.projects, state.permissions))
                    if (!session.chatOnly) {
                        Text(
                            session.branch,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            actions()
        }
    }
}

@Composable
internal fun PendingAction(session: CodeSession) {
    val instruction =
        when {
            session.openApproval != null && session.openQuestion != null -> "Open GAIA Code to review the actions and reply."
            session.openApproval != null -> "Open GAIA Code to review the pending actions."
            session.openQuestion != null -> "Open GAIA Code to reply."
            else -> return
        }
    Text(instruction, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun StateLabel(
    session: CodeSession,
    attention: Boolean = session.rawAttention() != null,
) {
    val colors = MaterialTheme.colorScheme
    val (color, icon) =
        when {
            attention -> colors.error to Icons.Outlined.ErrorOutline
            session.rawAttention() == "failure" -> colors.onSurfaceVariant to Icons.Outlined.ErrorOutline
            session.state == "review" -> colors.tertiary to Icons.Outlined.CheckCircle
            session.active -> colors.primary to Icons.Outlined.Pending
            else -> colors.onSurfaceVariant to Icons.Outlined.Pending
        }
    Surface(color = color.copy(alpha = 0.1f), contentColor = color, shape = MaterialTheme.shapes.small) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(15.dp))
            Text(session.statusLabel(), style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun CodeSession.statusLabel(): String =
    when {
        openApproval != null && openQuestion != null -> "Approval and reply needed"
        rawAttention() == "approval" -> "Approval needed"
        rawAttention() == "question" -> "Reply needed"
        state == "review" -> reviewStatus()
        knownStatus() -> state.replaceFirstChar(Char::titlecase)
        else -> "Read only"
    }

private fun CodeSession.reviewStatus() = if (rawAttention() == "failure") "Checks failed" else "Ready for review"

private fun CodeSession.knownStatus() = active || resumable || state in setOf("blocked", "failed", "stopped")

private fun LazyListScope.filterControls(
    state: CodeState,
    model: CodeViewModel,
    overview: TaskOverview,
) {
    val browser = state.browser
    val catalog = state.projects
    val canArchive = state.permissions?.archive == true && catalog != null
    val active = catalog?.projects?.find { it.id == browser.projectId }

    if (state.sessions.isNotEmpty()) item { SessionSearch(browser) { model.browser = it } }
    if (catalog != null) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    ProjectBar(catalog, active, model, !state.locked) { model.browser = browser.copy(projectId = it) }
                }
                if (canArchive) {
                    FilterChip(
                        browser.archived,
                        { model.browser = browser.copy(archived = !browser.archived) },
                        label = { Text("Archived · ${overview.archivedCount}") },
                    )
                }
            }
        }
    }

    if (state.sessions.isNotEmpty()) item { StatusFilters(state, model, overview) }
}

@Composable
private fun StatusFilters(
    state: CodeState,
    model: CodeViewModel,
    overview: TaskOverview,
) {
    val browser = state.browser
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TaskStatus.entries.forEach { status ->
            val count = overview.count(status)
            val selected = !browser.archived && status == state.status
            if (status == TaskStatus.ALL || count > 0 || selected) {
                FilterChip(
                    selected,
                    { model.filter(if (selected) TaskStatus.ALL else status) },
                    label = { Text("${status.title} · $count") },
                )
            }
        }
    }
}
