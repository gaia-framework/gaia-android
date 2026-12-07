package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.model.WorkflowCapabilities
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun WorkflowCapabilities.recognizes(definition: JsonObject): Boolean {
    val version = (definition["schemaVersion"] as? JsonPrimitive)?.content?.toIntOrNull()
    if (version != 1 || version !in schemaVersions) return false
    val nodes = definition["nodes"] as? JsonArray ?: return false
    return nodes.all { value ->
        val node = value as? JsonObject
        val kind = (node?.get("kind") as? JsonPrimitive)?.content
        kind in WorkflowGraphEditor.supportedKinds && kind in nodeKinds
    }
}

internal fun WorkflowsViewModel.refreshActivity() {
    val id = current.selected?.id ?: return
    action {
        val runs = repository.executions(id)
        val bindings = repository.bindings(id)
        update { it.copy(executions = runs, bindings = bindings) }
        current.run?.id?.let { inspectRun(it) }
    }
}

internal val WorkflowsState.canUseVersion: Boolean get() {
    if (!canEdit || !hasPublishedPin) return false
    val candidate = versions.first { it.version == chosenVersion }
    return capabilities?.recognizes(candidate.definition) == true
}

internal val WorkflowsState.hasPublishedPin: Boolean get() =
    selected != null &&
        versionLoad == WorkflowLoad.Ready &&
        versions.any { it.version == chosenVersion }

internal fun List<com.gaiaframework.gaia.core.model.WorkflowSnapshot>.validPin(
    selected: Int?,
    latest: Int?,
): Int? = listOfNotNull(selected, latest).firstOrNull { candidate -> any { it.version == candidate } } ?: maxOfOrNull { it.version }
