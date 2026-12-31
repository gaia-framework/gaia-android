package com.gaiaframework.gaia.feature.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.Project
import com.gaiaframework.gaia.core.model.ProjectDraft

private const val PROJECT_ONLY_MODE = "project-only"

@Composable
internal fun ProjectUiState.ProjectAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissLabel: String = "Cancel",
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismissRequest() },
        title = title,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error != null) {
                    Text(
                        error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                text()
            }
        },
        confirmButton = confirmButton,
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismissRequest) { Text(dismissLabel) }
        },
    )
}

@Composable
internal fun ProjectDialogDraft.ChoiceDialog(
    title: String,
    choices: List<Pair<String, String>>,
    state: ProjectUiState,
    close: () -> Unit,
    select: (String) -> Unit,
) {
    state.ProjectAlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            LazyColumn {
                item {
                    Text(
                        "Future messages use this project’s context. Existing messages stay in the chat.",
                    )
                }
                if (choices.isEmpty()) item { Text("No available chats.") }
                items(choices) { (id, label) ->
                    androidx.compose.material3.FilterChip(
                        selected = selected == id,
                        enabled = !state.busy,
                        onClick = { selected = id },
                        label = { Text(label) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !state.busy && selected != null, onClick = { selected?.let(select) }) {
                Text("Move chat")
            }
        },
    )
}

@Composable
internal fun Choice(
    label: String,
    id: String,
    choices: List<Pair<String, String>>,
    enabled: Boolean,
    select: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(enabled = enabled, onClick = { expanded = true }) {
            Text("$label: " + (choices.find { it.first == id }?.second ?: "Unavailable"))
        }
        DropdownMenu(expanded = enabled && expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { (key, title) ->
                DropdownMenuItem(
                    text = { Text(title) },
                    onClick = {
                        select(key)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
internal fun ProjectDialogDraft.ProjectEditor(
    project: Project?,
    state: ProjectUiState,
    close: () -> Unit,
    action: (String) -> Unit,
    save: (ProjectDraft) -> Unit,
) {
    state.ProjectAlertDialog(
        onDismissRequest = close,
        title = { Text(if (project == null) "New project" else "Project settings") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, enabled = !state.busy)
                OutlinedTextField(
                    instructions,
                    { instructions = it },
                    label = { Text("Project instructions") },
                    enabled = !state.busy,
                )
                if (project?.memoryMode != PROJECT_ONLY_MODE) {
                    Choice(
                        "Memory",
                        mode,
                        listOf("default" to "Default", PROJECT_ONLY_MODE to "Project-only"),
                        enabled = !state.busy,
                    ) {
                        mode = it
                    }
                }
                Text(
                    if (mode == PROJECT_ONLY_MODE) {
                        "Only this project's memories, identity journal, history and Knowledge are eligible."
                    } else {
                        "Personal and Default-project context is eligible."
                    },
                )
                if (project != null && project.memoryMode != mode) {
                    Text("Saving makes this project permanently project-only.")
                }
                Choice(
                    "Default Assistant",
                    assistant,
                    listOf("" to "No Assistant") + state.assistants.map { it.id to it.name },
                    enabled = !state.busy,
                ) {
                    assistant = it
                }
                if (project != null) ProjectManagementActions(project, !state.busy, action)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.busy && name.isNotBlank(),
                onClick = {
                    save(ProjectDraft(name, instructions, mode, assistant.ifEmpty { null }))
                },
            ) {
                Text("Save")
            }
        },
    )
}

@Composable
internal fun ProjectDialogDraft.ProjectChatDialog(
    project: Project,
    state: ProjectUiState,
    close: () -> Unit,
    create: (String, String?) -> Unit,
) {
    val chosen =
        state.assistants.find {
            it.id == if (assistant == "inherit") project.defaultAssistantId else assistant
        }
    val modelId = chosen?.model ?: model
    state.ProjectAlertDialog(
        onDismissRequest = close,
        title = { Text("New project chat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(
                    "Assistant",
                    assistant,
                    listOf("inherit" to "Project default", "" to "No Assistant") +
                        state.assistants.map { it.id to it.name },
                    enabled = !state.busy,
                ) {
                    assistant = it
                }
                if (chosen == null) {
                    Choice("Model", model, state.models.map { it.id to it.name }, enabled = !state.busy) { model = it }
                } else {
                    Text(chosen.name + " · " + modelId)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.busy && modelId.isNotBlank(),
                onClick = { create(modelId, assistant.takeUnless { it == "inherit" }) },
            ) {
                Text("Create chat")
            }
        },
    )
}

@Composable
private fun ProjectManagementActions(
    project: Project,
    enabled: Boolean,
    action: (String) -> Unit,
) {
    TextButton(enabled = enabled, onClick = { action("pin") }) {
        Text(if (project.pinned) "Unpin project" else "Pin project")
    }
    TextButton(enabled = enabled, onClick = { action("delete") }) { Text("Delete project") }
}
