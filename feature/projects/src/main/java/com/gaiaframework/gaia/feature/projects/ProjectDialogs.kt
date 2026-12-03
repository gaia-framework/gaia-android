package com.gaiaframework.gaia.feature.projects

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.gaiaframework.gaia.core.model.Project

@Composable
internal fun ProjectActions.Dialogs() {
    val project = state.current
    val key = ui.dialog.substringBefore(':')
    if (key == "edit") {
        Editor()
        return
    }
    if (project == null) return
    when (key) {
        "entry",
        "deleteEntry" -> EntryAction(project, key)
        "chat" -> NewChat(project)
        "move" -> Move(project)
        "memory" -> Memory(project)
        "delete",
        "detach" -> ConfirmRemoval(project)
    }
}

@Composable
private fun ProjectActions.Entry(
    project: Project,
    entry: com.gaiaframework.gaia.core.model.ProjectContextItem,
    knowledge: Boolean,
) {
    val draft = ui.draft
    state.ProjectAlertDialog(
        onDismissRequest = ::close,
        title = { Text(if (knowledge) "Manage reference" else "Manage memory") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(entry.label)
                Choice(
                    "Destination",
                    draft.target,
                    listOf("" to "Personal") + state.projects.map { it.id to it.name },
                    enabled = !state.busy,
                ) {
                    draft.target = it
                }
                if (draft.target != project.id) Text("Moving changes where GAIA can retrieve this item.")
                if (knowledge) DocumentActions(project, entry)
                TextButton(enabled = !state.busy, onClick = { openDialog("deleteEntry:${entry.id}") }) { Text("Delete") }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.busy && draft.target != project.id,
                onClick = {
                    model.perform {
                        moveEntry(entry.id, knowledge, draft.target.ifEmpty { null })
                        close()
                        model.refreshAfterWrite { model.refreshContext(project.id, knowledge) }
                    }
                },
            ) {
                Text("Move")
            }
        },
        dismissLabel = "Close",
    )
}

@Composable
private fun ProjectActions.DocumentActions(
    project: Project,
    entry: com.gaiaframework.gaia.core.model.ProjectContextItem,
) {
    if (entry.originalAvailable) {
        TextButton(
            enabled = !state.busy,
            onClick = { model.downloadOriginal(entry.id, entry.label) },
        ) {
            Text("Save original")
        }
    }
    if (entry.status == "failed") {
        TextButton(
            enabled = !state.busy,
            onClick = {
                model.perform {
                    retry(entry.id)
                    close()
                    model.refreshAfterWrite { model.refreshContext(project.id, true) }
                }
            }
        ) {
            Text("Retry processing")
        }
    }
}

@Composable
private fun ProjectActions.DeleteEntry(
    project: Project,
    entry: com.gaiaframework.gaia.core.model.ProjectContextItem,
    knowledge: Boolean,
) {
    state.ProjectAlertDialog(
        onDismissRequest = ::close,
        title = { Text("Delete this item?") },
        text = { Text(entry.label) },
        confirmButton = {
            TextButton(
                enabled = !state.busy,
                onClick = {
                    model.perform {
                        deleteEntry(entry.id, knowledge)
                        close()
                        model.refreshAfterWrite { model.refreshContext(project.id, knowledge) }
                    }
                },
            ) {
                Text("Delete")
            }
        },
    )
}

@Composable
private fun ProjectActions.Editor() {
    val project = state.current
    ui.draft.ProjectEditor(
        project,
        state,
        ::close,
        { action ->
            if (action == "delete") {
                openDialog("delete")
            } else if (project != null) {
                model.perform {
                    model.acceptProject(pin(project))
                    close()
                    model.refreshAfterWrite { model.reload(project.id) }
                }
            }
        },
    ) { draft ->
        model.perform {
            val saved = save(project, draft)
            model.acceptProject(saved)
            close()
            model.refreshAfterWrite { model.reload(saved.id) }
        }
    }
}

@Composable
private fun ProjectActions.NewChat(project: Project) {
    ui.draft.ProjectChatDialog(project, state, ::close) { modelId, assistant ->
        model.startChat(project.id, modelId, assistant)
    }
}

@Composable
private fun ProjectActions.Move(project: Project) {
    ui.draft.ChoiceDialog(
        "Move a chat here",
        state.chats.filter { it.projectId != project.id }.map { it.id to it.title },
        state,
        ::close,
    ) {
        model.perform {
            move(it, project.id)
            close()
            model.refreshAfterWrite { model.reload(project.id) }
        }
    }
}

@Composable
private fun ProjectActions.Memory(project: Project) {
    val draft = ui.draft
    state.ProjectAlertDialog(
        onDismissRequest = ::close,
        title = { Text("Add project memory") },
        text = { OutlinedTextField(draft.memory, { draft.memory = it }, enabled = !state.busy, label = { Text("Memory") }) },
        confirmButton = {
            TextButton(
                enabled = !state.busy && draft.memory.isNotBlank(),
                onClick = {
                    model.perform {
                        remember(project.id, draft.memory.trim())
                        close()
                        model.refreshAfterWrite { model.refreshContext(project.id, false) }
                    }
                },
            ) {
                Text("Save")
            }
        },
    )
}

@Composable
private fun ProjectActions.ConfirmRemoval(project: Project) {
    val deleting = ui.dialog == "delete"
    val chat = ui.dialog.substringAfter(':')
    state.ProjectAlertDialog(
        onDismissRequest = ::close,
        title = { Text(if (deleting) "Delete this project?" else "Move chat out of project?") },
        text = {
            Text(
                if (deleting) {
                    "Project memories and Knowledge must be moved or deleted first."
                } else {
                    "Future messages will use ordinary chat context."
                }
            )
        },
        confirmButton = {
            TextButton(
                enabled = !state.busy,
                onClick = {
                    model.perform {
                        if (deleting) delete(project.id) else move(chat, null)
                        if (deleting) model.forgetProject(project.id)
                        close()
                        model.refreshAfterWrite { model.reload(if (deleting) null else project.id) }
                    }
                }
            ) {
                Text(if (deleting) "Delete" else "Move")
            }
        },
    )
}

@Composable
private fun ProjectActions.EntryAction(project: Project, key: String) {
    val knowledge = state.section == ProjectSection.KNOWLEDGE
    val entry =
        (if (knowledge) state.documents else state.memories).find {
            it.id == ui.dialog.substringAfter(':')
        } ?: return
    if (key == "entry") Entry(project, entry, knowledge) else DeleteEntry(project, entry, knowledge)
}
