package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.WorkflowPage
import com.gaiaframework.gaia.core.model.WorkflowRecord
import com.gaiaframework.gaia.core.model.WorkflowStatusFilter
import kotlinx.serialization.json.JsonArray

enum class WorkflowLoad { Loading, Ready, Failed }

data class WorkflowCatalog(
    val query: String = "",
    val filter: WorkflowStatusFilter = WorkflowStatusFilter.Active,
    val records: List<WorkflowRecord> = emptyList(),
    val nextCursor: String? = null,
    val load: WorkflowLoad = WorkflowLoad.Ready,
) {
    fun forSearch(
        search: String,
        status: WorkflowStatusFilter,
    ): WorkflowCatalog = if (query == search && filter == status) this else WorkflowCatalog(query = search, filter = status)

    fun withPage(
        page: WorkflowPage,
        append: Boolean,
    ): WorkflowCatalog =
        copy(records = if (append) (records + page.records).distinctBy { it.id } else page.records, nextCursor = page.nextCursor)
}

internal suspend fun WorkflowsViewModel.refreshCatalog(
    query: String,
    append: Boolean = false,
    filter: WorkflowStatusFilter = current.catalog.filter,
) {
    val previous = current.catalog.forSearch(query, filter)
    val cursor = if (append) previous.nextCursor ?: return else null
    update { it.copy(catalog = previous.copy(load = WorkflowLoad.Loading)) }
    try {
        val page = repository.list(query, cursor, filter)
        update { it.copy(catalog = previous.withPage(page, append).copy(load = WorkflowLoad.Ready)) }
    } catch (
        cancelled: kotlinx.coroutines.CancellationException,
    ) {
        throw cancelled
    } catch (_: Exception) {
        update { it.copy(catalog = previous.copy(load = WorkflowLoad.Failed)) }
    }
}

@Composable
internal fun WorkflowCatalogPicker(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    var query by rememberSaveable { mutableStateOf(state.catalog.query) }
    val changeQuery: (String) -> Unit = { value ->
        query = value.take(160)
        if (value.isEmpty() && state.catalog.query.isNotEmpty()) {
            model.action { model.refreshCatalog("") }
        }
    }
    LibrarySearch("Search workflows", query, changeQuery, enabled = !state.busy) {
        model.action { model.refreshCatalog(query.trim()) }
    }
    Choices(WorkflowStatusFilter.entries.map { it.name to it.name }, state.catalog.filter.name) { status ->
        model.action { model.refreshCatalog(query.trim(), filter = WorkflowStatusFilter.valueOf(status)) }
    }
    CatalogStatus(state, model)
    CatalogRows(state, model)
}

@Composable
private fun CatalogStatus(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    when (state.catalog.load) {
        WorkflowLoad.Loading -> Text("Loading saved workflows…")
        WorkflowLoad.Failed -> {
            Text("Saved workflows could not be loaded.")
            TextButton(onClick = {
                model.action { model.refreshCatalog(state.catalog.query) }
            }, enabled = !state.busy) { Text("Retry saved workflows") }
        }
        WorkflowLoad.Ready -> if (state.catalog.records.isEmpty()) Text(catalogEmptyText(state.catalog))
    }
}

@Composable
private fun CatalogRows(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    state.catalog.records.forEach { row ->
        OutlinedCard(onClick = { model.select(row.id) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(row.name, style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LibraryStatus(if (row.archived) "Archived" else row.publishedVersion?.let { "Published v" + it } ?: "Draft only")
                    (row.draft["nodes"] as? JsonArray)?.size?.let { count ->
                        Text(
                            if (count == 1) "1 step" else "$count steps",
                            modifier = Modifier.padding(vertical = 4.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    if (state.catalog.nextCursor != null) {
        TextButton(onClick = { model.action { model.refreshCatalog(state.catalog.query, true) } }, enabled = !state.busy) {
            Text("Load more workflows")
        }
    }
}

internal fun catalogEmptyText(catalog: WorkflowCatalog): String =
    if (catalog.query.isNotBlank()) {
        "No saved workflows match this search."
    } else {
        when (catalog.filter) {
            WorkflowStatusFilter.Active -> "No active workflows yet."
            WorkflowStatusFilter.Archived -> "No archived workflows."
            WorkflowStatusFilter.All -> "No saved workflows yet."
        }
    }
