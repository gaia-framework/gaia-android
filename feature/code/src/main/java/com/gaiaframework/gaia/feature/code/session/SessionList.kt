package com.gaiaframework.gaia.feature.code.session

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.SessionGroup
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.feature.code.CodeState
import com.gaiaframework.gaia.feature.code.CodeViewModel
import com.gaiaframework.gaia.feature.code.projects.Organize
import com.gaiaframework.gaia.feature.code.projects.ProjectBar

@Composable
internal fun SessionList(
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
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        newTaskActions(state, model)
        if (state.sessions.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = browser.query,
                    onValueChange = { model.browser = browser.copy(query = it) },
                    label = { Text("Search sessions") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = {
                        if (browser.query.isNotEmpty()) {
                            IconButton(
                                onClick = { model.browser = browser.copy(query = "") },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Outlined.Close, "Clear search")
                            }
                        }
                    },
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
            item {
                Text(
                    state.emptyLabel,
                    Modifier.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
            Text(
                (if (pinned) "Pinned project · " else "") + title + " · " + group.size,
                Modifier.padding(vertical = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(group, key = { it.id }) { session ->
            val focus = LocalFocusManager.current
            SessionRow(
                session,
                session.id == state.detail?.id,
                !state.locked,
                onClick = {
                    focus.clearFocus()
                    model.open(session.id)
                },
            ) {
                if (catalog != null) Organize(catalog, session, state.permissions?.archive == true, model, !state.locked)
            }
        }
    }
}

@Composable
private fun SessionRow(
    session: CodeSession,
    isCurrent: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    actions: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    GaiaCard(
        modifier = Modifier.fillMaxWidth().semantics { selected = isCurrent }.clickable(enabled = enabled, onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = if (isCurrent) colors.secondaryContainer else colors.surfaceContainerLow),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    session.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "${session.repository} · ${session.host}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    StateLabel(session)
                    Text(
                        session.branch,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            actions()
        }
    }
}

@Composable
internal fun StateLabel(session: CodeSession) {
    val color =
        when {
            session.state == "failed" || session.state == "blocked" -> MaterialTheme.colorScheme.error
            session.approval != null || session.state == "review" || session.active -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    Text(session.statusLabel(), style = MaterialTheme.typography.labelLarge, color = color)
}

private fun CodeSession.statusLabel(): String =
    when {
        approval != null && question != null -> "Approval and reply needed"
        approval != null -> "Approval needed"
        question != null -> "Reply needed"
        state == "review" -> "Ready for review"
        knownStatus() -> state.replaceFirstChar(Char::titlecase)
        else -> "Read only"
    }

private fun CodeSession.knownStatus() = active || resumable || state == "blocked"
