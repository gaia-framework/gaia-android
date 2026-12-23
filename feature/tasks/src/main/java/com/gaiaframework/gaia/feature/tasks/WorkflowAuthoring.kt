package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.model.WorkflowBinding
import com.gaiaframework.gaia.core.model.WorkflowRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

fun WorkflowsViewModel.editableAction(work: suspend () -> Unit) =
    action {
        check(current.canEdit) { "This workflow is read-only." }
        work()
    }

fun WorkflowsViewModel.archive(record: WorkflowRecord) =
    editableAction {
        check(current.selected?.id == record.id) { "The selected workflow changed." }
        val archived = repository.archive(record.id, record.revision)
        update {
            it.copy(
                selected = archived,
                name = archived.name,
                draft = WorkflowGraphEditor.show(archived.draft),
                resources = WorkflowGraphEditor.show(archived.resourceBindings),
            )
        }
        refreshCatalog(current.catalog.query)
    }

fun WorkflowsViewModel.connect(
    edgeId: String,
    target: String,
) = editableAction {
    val graph = WorkflowGraphEditor.connect(WorkflowGraphEditor.parse(current.draft), edgeId, target)
    editGraph(WorkflowGraphEditor.show(graph))
}

fun WorkflowsViewModel.insert(
    node: String,
    target: String,
) = editableAction {
    val graph = WorkflowGraphEditor.insert(WorkflowGraphEditor.parse(current.draft), WorkflowGraphEditor.parse(node), target)
    editGraph(WorkflowGraphEditor.show(graph))
}

fun WorkflowsViewModel.save() =
    editableAction {
        val record = saveDraft()
        update { it.copy(message = "Saved draft revision " + record.revision) }
    }

fun WorkflowsViewModel.publish() =
    editableAction {
        val record = saveDraft()
        val diagnostics = repository.validate(record.id, record.draft)
        require(diagnostics.isEmpty()) { diagnostics.joinToString("\n") }
        val version = command("publish:" + record.id + ":" + record.revision) { repository.publish(record.id, record.revision, it) }
        update {
            it.copy(
                selected = record.copy(publishedVersion = version),
                chosenVersion = it.chosenVersion ?: version,
                message = "Published version $version.",
            )
        }
        refreshVersions(record.id)
    }

fun WorkflowsViewModel.bind(
    source: String,
    mapping: String,
) = editableAction {
    val record = requireNotNull(current.selected)
    val version = requireNotNull(current.chosenVersion) { "Publish a version first." }
    check(current.canUseVersion) { "This version needs a newer server or app to create a trigger." }
    repository.bind(
        record.id,
        buildJsonObject {
            put("source", WorkflowGraphEditor.parse(source))
            put("version", version)
            put("runtimeProfile", current.profile)
            put("mapping", WorkflowGraphEditor.parse(mapping))
        },
    )
    refreshBindings(record.id)
}

fun WorkflowsViewModel.toggle(binding: WorkflowBinding) =
    editableAction {
        val id = requireNotNull(current.selected).id
        repository.setBinding(id, binding.id, if (binding.status == "active") "paused" else "active")
        refreshBindings(id)
    }

fun WorkflowsViewModel.exportTemplate() =
    action {
        val item = requireNotNull(current.selected)
        check(current.hasPublishedPin) { "Choose a published version to export." }
        val template =
            repository.export(
                item.id,
                requireNotNull(current.chosenVersion) { "Publish a version first." },
            )
        update { it.copy(template = WorkflowGraphEditor.show(template)) }
    }

fun WorkflowsViewModel.importTemplate(
    template: String,
    bindings: String,
    projectId: String? = null,
) = action {
    val item = repository.importTemplate(WorkflowGraphEditor.parse(template), WorkflowGraphEditor.parse(bindings), projectId)
    // The server has already created the draft. A failed read must not offer a second import.
    update { it.copy(template = "", requestedExecution = null) }
    try {
        open(item)
        update { it.copy(message = "Imported ${item.name} as a new draft.") }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        update {
            it.copy(
                message = "Imported ${item.name}. Reopen it from Saved workflows to load the remaining details.",
                retryReads = it.selected?.id == item.id,
            )
        }
    }
    refreshCatalog(current.catalog.query)
}

private suspend fun WorkflowsViewModel.refreshBindings(id: String) {
    val bindings = repository.bindings(id)
    update { it.copy(bindings = bindings) }
}

internal fun matchesSavedJson(
    text: String,
    value: kotlinx.serialization.json.JsonObject,
): Boolean = runCatching { WorkflowGraphEditor.parse(text) == value }.getOrDefault(false)

internal fun WorkflowsState.afterSaving(
    submitted: WorkflowsState,
    record: WorkflowRecord,
) = copy(
    selected = record,
    name = if (name == submitted.name) record.name else name,
    draft = if (draft == submitted.draft) WorkflowGraphEditor.show(record.draft) else draft,
    resources = if (resources == submitted.resources) WorkflowGraphEditor.show(record.resourceBindings) else resources,
)

private suspend fun WorkflowsViewModel.saveDraft(): WorkflowRecord {
    val submitted = current
    val graph = WorkflowGraphEditor.parse(submitted.draft)
    val resources = WorkflowGraphEditor.parse(submitted.resources)
    val name = submitted.name.trim()
    require(name.isNotBlank()) { "Enter a workflow name." }
    var record = current.selected ?: repository.create(name, graph)
    update { it.copy(selected = record) }
    if (record.name != name) {
        record = repository.rename(record.id, name, record.revision)
        update { it.copy(selected = record) }
    }

    val newResources = resources.takeIf { it != record.resourceBindings }
    if (record.draft != graph || newResources != null) record = repository.save(record.id, graph, record.revision, newResources)
    update { it.afterSaving(submitted, record) }
    refreshCatalog(current.catalog.query)
    return record
}
