package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.domain.features.WorkflowDefinitions
import com.gaiaframework.gaia.core.model.WorkflowPage
import com.gaiaframework.gaia.core.model.WorkflowRecord
import com.gaiaframework.gaia.core.model.WorkflowStatusFilter
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

internal fun pinChild(
    target: JsonObject,
    id: String,
    version: Int,
) = JsonObject(target + mapOf("workflowId" to JsonPrimitive(id), "version" to JsonPrimitive(version)))

internal data class ChildPage(
    val choices: List<WorkflowRecord> = emptyList(),
    val more: String? = null,
) {
    fun append(
        page: WorkflowPage,
        projectId: String?,
        parentId: String?,
    ): ChildPage {
        val eligible = page.records.filter { it.projectId == projectId && it.id != parentId && !it.archived && it.publishedVersion != null }
        return ChildPage((choices + eligible).distinctBy { it.id }, page.nextCursor)
    }
}

@Composable
internal fun ChildWorkflowPicker(
    target: JsonObject,
    model: WorkflowsViewModel,
    select: (JsonObject) -> Unit,
) {
    val savedId = (target["workflowId"] as? JsonPrimitive)?.content.orEmpty()
    val version = (target["version"] as? JsonPrimitive)?.intOrNull
    val parent = model.current.selected
    var opened by remember { mutableStateOf(false) }
    if (savedId.isNotBlank()) {
        val name =
            workflowLookup(savedId, model, parent?.projectId) {
                model.repository
                    .get(savedId)
                    .takeIf { it.projectId == parent?.projectId }
                    ?.name
            }
        Text(listOfNotNull(name.value ?: savedId, version?.let { "v" + it }).joinToString(" · "))
    }
    TextButton(onClick = { opened = !opened }) { Text(if (opened) "Close child picker" else "Choose child workflow") }
    if (opened) {
        ChildWorkflowSearch(model.repository, parent) { id, pinned ->
            select(pinChild(target, id, pinned))
            opened = false
        }
    }
}

@Composable
private fun ChildWorkflowSearch(
    repo: WorkflowDefinitions,
    parent: WorkflowRecord?,
    select: (String, Int) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var candidate by remember(query, parent?.id) { mutableStateOf<WorkflowRecord?>(null) }
    Field("Find child workflow", query) { query = it }
    PagedWorkflowOptions(query, parent?.id, "child workflows", { search, cursor ->
        val page = ChildPage().append(repo.list(search, cursor, WorkflowStatusFilter.Active), parent?.projectId, parent?.id)
        OptionPage(page.choices, page.more) { it.id }
    }) { rows ->
        rows.forEach { record ->
            androidx.compose.material3.FilterChip(
                selected = candidate?.id == record.id,
                onClick = { candidate = record },
                label = { Text(record.name) },
            )
        }
    }
    candidate?.let { record ->
        Text("Published versions of " + record.name)
        PublishedChildVersions(repo, record.id) { select(record.id, it) }
    }
}

@Composable
private fun PublishedChildVersions(
    repo: WorkflowDefinitions,
    candidate: String,
    select: (Int) -> Unit,
) {
    var retry by remember(candidate) { mutableIntStateOf(0) }
    val result =
        workflowLookup(repo, candidate, retry) {
            repo
                .versions(candidate)
                .map { it.version }
                .distinct()
                .sortedDescending()
        }
    when {
        result.failed -> TextButton(onClick = { retry++ }) { Text("Retry loading versions") }
        result.value == null -> Text("Loading versions…")
        result.value.isEmpty() -> Text("No published versions available.")
        else -> result.value.forEach { version -> TextButton(onClick = { select(version) }) { Text("Use version " + version) } }
    }
}
