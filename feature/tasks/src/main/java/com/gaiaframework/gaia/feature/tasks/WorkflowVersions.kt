package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.model.WorkflowBinding
import com.gaiaframework.gaia.core.model.WorkflowSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

fun WorkflowsViewModel.exportDraft() =
    action {
        val row = requireNotNull(current.selected)
        val template = repository.export(row.id, null)
        update { it.copy(template = WorkflowGraphEditor.show(template)) }
    }

fun WorkflowsViewModel.retireBinding(binding: WorkflowBinding) =
    editableAction {
        val row = requireNotNull(current.selected)
        repository.retireBinding(row.id, binding.id)
        val bindings = repository.bindings(row.id)
        update { it.copy(bindings = bindings) }
    }

private fun WorkflowsViewModel.dryValidate() =
    editableAction {
        val id = requireNotNull(current.selected?.id) { "Save the workflow before server validation." }
        val resources = WorkflowGraphEditor.parse(current.resources).takeIf { it != current.selected?.resourceBindings }
        val errors = repository.validate(id, WorkflowGraphEditor.parse(current.draft), resources)
        update { it.copy(diagnostics = errors, message = if (errors.isEmpty()) "Draft is valid." else "Review the validation issues.") }
    }

private fun WorkflowsViewModel.restore(version: WorkflowSnapshot) =
    editableAction {
        val record = requireNotNull(current.selected)
        check(current.capabilities?.recognizes(version.definition) == true) { "This version needs a newer server or app to edit." }
        val bindings = version.resourceBindings.takeIf { it != record.resourceBindings }
        val saved = repository.save(record.id, version.definition, record.revision, bindings)
        update {
            it.copy(
                selected = saved,
                draft = WorkflowGraphEditor.show(saved.draft),
                resources = WorkflowGraphEditor.show(saved.resourceBindings),
                diagnostics = emptyList(),
                message =
                    "Restored version " + version.version + " to the draft.",
            )
        }
    }

@Composable
internal fun WorkflowVersionPanel(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    var open by remember(state.selected?.id) { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) { Text("Published versions") }
    if (!open) return
    when (state.versionLoad) {
        WorkflowLoad.Loading -> Text("Loading published versions…")
        WorkflowLoad.Failed -> {
            Text("Published versions could not be loaded.")
            TextButton(
                onClick = { state.selected?.id?.let { id -> model.action { model.refreshVersions(id) } } },
                enabled = !state.busy,
            ) { Text("Retry versions") }
        }
        WorkflowLoad.Ready -> PublishedSnapshots(state, model)
    }
}

@Composable
private fun PublishedSnapshots(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    if (state.versions.isEmpty()) {
        Text("No published versions yet.")
        if (state.canEdit) Text("Publish the draft to start runs or add triggers.")
        return
    }
    Text("Latest published version is " + state.versions.maxOf { it.version } + ".")
    Choices(state.versions.map { it.version.toString() to ("Version " + it.version) }, state.chosenVersion?.toString()) { id ->
        model.update { it.copy(chosenVersion = id.toInt()) }
    }
    val version = state.versions.find { it.version == state.chosenVersion } ?: return
    Text("New runs, new triggers and published exports use version " + version.version + ".")
    CompareVersion(version, state)
    var restoring by remember(version.version) { mutableStateOf(false) }
    if (state.canEdit &&
        state.capabilities?.recognizes(version.definition) == true
    ) {
        TextButton(onClick = { restoring = true }, enabled = !state.busy) { Text("Restore to draft") }
    }
    if (restoring) {
        AlertDialog(
            onDismissRequest = { restoring = false },
            title = { Text("Restore version " + version.version + "?") },
            text = { Text("This replaces the saved draft and any local edits.") },
            confirmButton = {
                TextButton(onClick = {
                    restoring = false
                    model.restore(version)
                }) { Text("Restore draft") }
            },
            dismissButton = { TextButton(onClick = { restoring = false }) { Text("Keep draft") } },
        )
    }
}

@Composable
private fun CompareVersion(
    version: WorkflowSnapshot,
    state: WorkflowsState,
) {
    var compare by remember(version.version) { mutableStateOf(false) }
    TextButton(onClick = { compare = !compare }) { Text(if (compare) "Hide differences" else "Compare with draft") }
    if (compare) {
        val diff =
            remember(version, state.draft, state.resources) {
                runCatching {
                    workflowDifferences(version.definition, WorkflowGraphEditor.parse(state.draft)) +
                        workflowDifferences(version.resourceBindings, WorkflowGraphEditor.parse(state.resources), "Bindings")
                }.getOrElse { listOf("Draft contains invalid JSON.") }
            }
        if (diff.isEmpty()) Text("Draft matches this version.") else diff.forEach { Text(it) }
    }
}

internal fun workflowDifferences(
    from: JsonElement?,
    to: JsonElement?,
    path: String = "Definition",
): List<String> {
    if (from == to) return emptyList()
    if (from is JsonObject && to is JsonObject) {
        return (from.keys + to.keys).sorted().flatMap { key -> workflowDifferences(from[key], to[key], path + "." + key) }
    }
    if (from is kotlinx.serialization.json.JsonArray && to is kotlinx.serialization.json.JsonArray) {
        val old = byId(from)
        val next = byId(to)
        if (old.size == from.size && next.size == to.size) return workflowDifferences(JsonObject(old), JsonObject(next), path)
    }
    return listOf(differenceDescription(from, to, path))
}

private fun differenceDescription(
    from: JsonElement?,
    to: JsonElement?,
    path: String,
): String =
    when {
        from == null -> "Added " + path
        to == null -> "Removed " + path
        else -> "Changed " + path
    }

private fun byId(array: kotlinx.serialization.json.JsonArray) =
    array
        .mapNotNull { value ->
            val item = value as? JsonObject ?: return@mapNotNull null
            val id = item["id"] as? kotlinx.serialization.json.JsonPrimitive ?: return@mapNotNull null
            id.content to value
        }.toMap()

@Composable
internal fun WorkflowContractsPanel(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) { Text("Schemas and resource bindings") }
    if (open) {
        val graph = remember(state.draft) { runCatching { WorkflowGraphEditor.parse(state.draft) }.getOrNull() }
        if (graph != null) WorkflowSchemas(graph, model)
        WorkflowResourceSlots(state.resources, model.resourceDirectory) { value -> model.update { it.copy(resources = value) } }
        Field("Resource bindings JSON", state.resources) { value -> model.update { it.copy(resources = value) } }
    }
    if (state.selected != null) TextButton(onClick = model::dryValidate, enabled = !state.busy) { Text("Validate draft") }
    state.diagnostics.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
internal fun RetireBinding(
    binding: WorkflowBinding,
    busy: Boolean,
    retire: () -> Unit,
) {
    if (binding.status == "retired") return
    var confirming by remember(binding.id) { mutableStateOf(false) }
    TextButton(onClick = { confirming = true }, enabled = !busy) { Text("Retire trigger") }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Retire this trigger?") },
            text = { Text("Existing executions remain available. This binding cannot be activated again.") },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    retire()
                }) { Text("Retire") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Keep trigger") } },
        )
    }
}

@Composable
private fun WorkflowSchemas(
    graph: JsonObject,
    model: WorkflowsViewModel,
) {
    listOf("inputSchema", "outputSchema").forEach { key ->
        var raw by remember(graph[key]) { mutableStateOf(graph[key]?.let(WorkflowGraphEditor::show).orEmpty()) }
        Field(if (key == "inputSchema") "Input schema" else "Output schema", raw) { raw = it }
        val valid = raw.isBlank() || runCatching { WorkflowGraphEditor.parse(raw) }.isSuccess
        TextButton(onClick = {
            val changed =
                if (raw.isBlank()) {
                    JsonObject(
                        graph - key,
                    )
                } else {
                    JsonObject(graph + (key to WorkflowGraphEditor.parse(raw)))
                }
            model.editGraph(WorkflowGraphEditor.show(changed))
        }, enabled = valid) { Text(if (key == "inputSchema") "Apply input schema" else "Apply output schema") }
    }
}

internal suspend fun WorkflowsViewModel.refreshVersions(id: String) {
    update { it.copy(versionLoad = WorkflowLoad.Loading) }
    try {
        val versions = repository.versions(id).sortedByDescending { it.version }
        update {
            it.copy(
                versions = versions,
                versionLoad = WorkflowLoad.Ready,
                chosenVersion = versions.validPin(it.chosenVersion, it.selected?.publishedVersion),
            )
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        update { it.copy(versionLoad = WorkflowLoad.Failed) }
    }
}
