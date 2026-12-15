package com.gaiaframework.gaia.feature.projects

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.designsystem.GaiaIconTile
import com.gaiaframework.gaia.core.model.Project

@Composable
fun ProjectsScreen(
    model: ProjectsViewModel,
    openRoute: (String) -> Unit,
    pickFile: (String) -> Unit,
    saveFile: (String, ByteArray) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val project = state.current
    val ui = model.navigation
    BackHandler(enabled = project != null && ui.dialog.isEmpty()) { model.select(null) }
    ProjectResults(model, openRoute, saveFile)
    val actions = ProjectActions(model, state, ui, openRoute, pickFile)
    actions.Content()
    actions.Dialogs()
}

@Composable
private fun ProjectResults(
    model: ProjectsViewModel,
    openRoute: (String) -> Unit,
    saveFile: (String, ByteArray) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val navigate by rememberUpdatedState(openRoute)
    val export by rememberUpdatedState(saveFile)

    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            model.navigation.pendingResult.collect { result ->
                if (result != null && model.navigation.claimResult(result)) {
                    when (result) {
                        is ProjectResult.Chat -> navigate("chat/${result.id}")
                        is ProjectResult.Original -> export(result.name, result.bytes)
                    }
                }
            }
        }
    }
}

internal class ProjectActions(
    val model: ProjectsViewModel,
    val state: ProjectUiState,
    val ui: ProjectNavigation,
    val openRoute: (String) -> Unit,
    val pickFile: (String) -> Unit,
) {
    val project
        get() = state.current

    fun openDialog(dialog: String) {
        model.setError(null)
        ui.open(dialog, model.state.value)
    }

    fun close() {
        ui.close()
    }
}

@Composable
private fun ProjectActions.Content() {
    val selected = state.current
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Header(state.error.takeIf { ui.dialog.isEmpty() }) }
        if (selected != null) item { Tabs() }
        item { Toolbar() }
        if (selected == null) {
            folders(this)
        } else {
            if (state.section == ProjectSection.CHATS) chats(this, selected) else entries(this)
        }
    }
}

@Composable
private fun ProjectActions.Header(error: String?) {
    val project = state.current

    GaiaHeading(project?.name ?: "Projects")
    if (project != null) {
        Text(
            if (project.memoryMode == "project-only") "Project-only context" else "Default context",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        if (project.instructions.isNotBlank()) {
            var expanded by remember(project.id) { mutableStateOf(false) }
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Hide project instructions" else "Show project instructions")
            }
            if (expanded) Text(project.instructions)
        }
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun ProjectActions.Toolbar() {
    val project = state.current

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (project == null) {
            Button(
                onClick = { model.choices(false) { openDialog("edit") } },
                enabled = !state.busy,
            ) {
                Text("New project")
            }
        } else {
            TextButton(onClick = { model.select(null) }, enabled = !state.busy) {
                Text("All projects")
            }
            SectionAction(project)
            TextButton(onClick = { openRoute("insights-project/${project.id}") }, enabled = !state.busy) { Text("Insights") }
            TextButton(
                onClick = { model.choices(false) { openDialog("edit") } },
                enabled = !state.busy,
            ) {
                Text("Settings")
            }
        }
        TextButton(
            onClick = {
                if (project != null && state.section != ProjectSection.CHATS) {
                    model.context(project.id, state.section == ProjectSection.KNOWLEDGE)
                } else {
                    model.refresh()
                }
            },
            enabled = !state.busy,
        ) {
            Text("Refresh")
        }
    }
}

@Composable
private fun ProjectActions.SectionAction(project: Project) {
    when (state.section) {
        ProjectSection.KNOWLEDGE ->
            Button(onClick = { pickFile(project.id) }, enabled = !state.busy) {
                Text("Upload reference")
            }
        ProjectSection.MEMORIES ->
            Button(onClick = { openDialog("memory") }, enabled = !state.busy) {
                Text("Add memory")
            }
        ProjectSection.CHATS ->
            Button(
                onClick = { model.choices(true) { openDialog("chat") } },
                enabled = !state.busy,
            ) {
                Text("New chat")
            }
    }
}

private fun ProjectActions.folders(scope: androidx.compose.foundation.lazy.LazyListScope) {
    with(scope) {
        item {
            OutlinedTextField(
                ui.search,
                { ui.search = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search projects") },
                shape = MaterialTheme.shapes.medium,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                singleLine = true,
            )
        }
        val matches = state.projects.filter { it.name.contains(ui.search.trim(), true) }
        items(matches, key = { it.id }) { row ->
            GaiaCard(modifier = Modifier.fillMaxWidth()) {
                ListItem(
                    headlineContent = { Text(row.name, style = MaterialTheme.typography.titleMedium) },
                    leadingContent = { GaiaIconTile(Icons.Outlined.FolderOpen) },
                    supportingContent = if (row.pinned) ({ Text("Pinned") }) else null,
                    trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.fillMaxWidth().clickable(enabled = !state.busy) { model.select(row.id) },
                )
            }
        }
        if (matches.isEmpty() && !state.busy && state.error == null) {
            item { Text(if (state.projects.isEmpty()) "No projects yet." else "No matching projects.") }
        }
    }
}

@Composable
private fun ProjectActions.Tabs() {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        ProjectSection.entries.forEachIndexed { index, section ->
            SegmentedButton(
                selected = state.section == section,
                enabled = !state.busy,
                onClick = { model.selectSection(section) },
                shape = SegmentedButtonDefaults.itemShape(index, ProjectSection.entries.size),
            ) {
                Text(section.label)
            }
        }
    }
}

private fun ProjectActions.chats(
    scope: androidx.compose.foundation.lazy.LazyListScope,
    project: Project,
) {
    with(scope) {
        item {
            TextButton(onClick = { openDialog("move") }, enabled = !state.busy) {
                Text("Move a chat here")
            }
        }
        val chats = state.chats.filter { it.projectId == project.id }
        if (chats.isEmpty()) item { Text("No chats in this project.") }
        items(chats, key = { it.id }) { chat ->
            ListItem(
                headlineContent = { Text(chat.title) },
                modifier = Modifier.clickable { openRoute("chat/${chat.id}") },
                trailingContent = {
                    TextButton(
                        enabled = !state.busy,
                        onClick = { openDialog("detach:${chat.id}") },
                    ) {
                        Text("Move out")
                    }
                },
            )
        }
    }
}

private fun ProjectActions.entries(scope: androidx.compose.foundation.lazy.LazyListScope) {
    with(scope) {
        val knowledge = state.section == ProjectSection.KNOWLEDGE
        val rows = if (knowledge) state.documents else state.memories
        if (rows.isEmpty() && !state.busy) {
            item {
                Text(
                    if (knowledge) {
                        "No references in this project."
                    } else {
                        "No saved memories in this project."
                    },
                )
            }
        }
        items(rows, key = { it.id }) { row ->
            ListItem(
                headlineContent = { Text(row.label) },
                supportingContent = { row.status?.let { Text(it) } },
                modifier =
                    Modifier.clickable(enabled = !state.busy) { openDialog("entry:${row.id}") },
            )
        }
    }
}
