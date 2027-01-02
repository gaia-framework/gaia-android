package com.gaiaframework.gaia.feature.code.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeProject
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.acknowledgment
import com.gaiaframework.gaia.feature.code.CodeViewModel

@Composable private fun ProjectTool(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    click: () -> Unit,
) {
    IconButton(onClick = click, enabled = enabled) { Icon(icon, label) }
}

@Composable private fun Confirm(
    title: String,
    text: String,
    label: String,
    cancel: () -> Unit,
    accept: () -> Unit,
) {
    AlertDialog(onDismissRequest = cancel, title = {
        Text(title)
    }, text = { Text(text) }, confirmButton = { Button(accept) { Text(label) } }, dismissButton = { TextButton(cancel) { Text("Cancel") } })
}

@Composable internal fun ProjectBar(
    catalog: CodeProjects,
    current: CodeProject?,
    model: CodeViewModel,
    enabled: Boolean,
    filter: (String?) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TextButton({ menu = true }) {
                Text(current?.name ?: "All projects", Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("All projects") }, {
                    filter(null)
                    menu = false
                })
                catalog.projects.sortedByDescending { it.pinned }.forEach { p ->
                    DropdownMenuItem({ Text(if (p.pinned)"Pinned · ${p.name}" else p.name) }, {
                        filter(p.id)
                        menu = false
                    })
                }
                HorizontalDivider()
                if (current != null) {
                    DropdownMenuItem({ Text(if (current.pinned)"Unpin project" else "Pin project") }, {
                        model.changeProject(catalog, ProjectChange.PinProject(current.id, !current.pinned))
                        menu = false
                    }, enabled = enabled)
                    DropdownMenuItem({ Text("Rename") }, {
                        edit = "Rename"
                        name = current.name
                        menu = false
                    }, enabled = enabled)
                    DropdownMenuItem({ Text("Remove project") }, {
                        edit = "Remove"
                        menu = false
                    }, enabled = enabled)
                }
            }
        }
        ProjectTool(Icons.Outlined.CreateNewFolder, "New project", enabled) {
            edit = "Create"
            name = ""
        }
    }
    if (edit == "Remove" && current != null) {
        Confirm("Remove this project?", current.name, "Remove", { edit = null }) {
            model.changeProject(catalog, ProjectChange.Remove(current.id))
            edit = null
        }
    }
    if (edit in listOf("Create", "Rename")) {
        ProjectName("$edit project", name, { name = it }, { edit = null }) {
            val action = projectAction(current, edit, name)
            model.changeProject(catalog, action)
            edit = null
        }
    }
}

@Composable internal fun Organize(
    catalog: CodeProjects,
    session: CodeSession,
    access: CodeCapabilities?,
    model: CodeViewModel,
    enabled: Boolean,
) {
    var menu by remember { mutableStateOf(false) }
    val id = session.id
    val item = catalog.item(id)
    Box {
        ProjectTool(Icons.Outlined.MoreVert, "Organize session", enabled) { menu = true }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(if (item?.pinned == true)"Unpin" else "Pin") }, {
                menu = false
                model.changeProject(catalog, ProjectChange.Pin(id, item?.pinned != true))
            })
            session.acknowledgment(access, catalog)?.let { change ->
                DropdownMenuItem({ Text(if (change.acknowledged) "Acknowledge failure" else "Undo acknowledgment") }, {
                    menu = false
                    model.changeProject(catalog, change)
                })
            }
            if (access?.archive == true && !session.active) {
                val archived = catalog.archived(session)
                DropdownMenuItem({ Text(if (archived) "Restore session" else "Archive session") }, {
                    menu = false
                    model.changeProject(catalog, ProjectChange.Archive(session, !archived))
                })
            }
            if (item?.projectId != null) {
                DropdownMenuItem({ Text("Remove from project") }, {
                    menu = false
                    model.changeProject(catalog, ProjectChange.Assign(id, null))
                })
            }
            catalog.projects.filter { it.id != item?.projectId }.forEach { p ->
                DropdownMenuItem({ Text("Move to ${p.name}") }, {
                    menu = false
                    model.changeProject(catalog, ProjectChange.Assign(id, p.id))
                })
            }
        }
    }
}

private fun projectAction(
    current: CodeProject?,
    edit: String?,
    name: String,
): ProjectChange = if (edit == "Rename" && current != null) ProjectChange.Rename(current.id, name) else ProjectChange.Create(name)

@Composable private fun ProjectName(
    title: String,
    text: String,
    onChange: (String) -> Unit,
    dismiss: () -> Unit,
    accept: () -> Unit,
) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(text, onChange, label = { Text("Project name") }, maxLines = 6)
        }
    }, confirmButton = {
        Button(accept, enabled = text.isNotBlank()) { Text("Save") }
    }, dismissButton = { TextButton(dismiss) { Text("Cancel") } })
}
