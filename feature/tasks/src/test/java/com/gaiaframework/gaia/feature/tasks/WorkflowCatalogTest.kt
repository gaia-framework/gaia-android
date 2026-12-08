package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.model.WorkflowPage
import com.gaiaframework.gaia.core.model.WorkflowRecord
import com.gaiaframework.gaia.core.model.WorkflowSnapshot
import com.gaiaframework.gaia.core.model.WorkflowStatusFilter
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkflowCatalogTest {
    @Test
    fun formattingDoesNotCreateAnUnsavedDraftAndEditsDuringSaveArePreserved() {
        val graph = WorkflowGraphEditor.empty
        val row = WorkflowRecord("one", "Review", 2, 1, graph, "active")
        val saved = WorkflowsState(selected = row, name = row.name, draft = graph.toString(), resources = "{\n}")
        assertEquals(false, saved.hasLocalEdits)
        assertEquals(true, saved.copy(resources = "{").hasLocalEdits)
        val typed = saved.copy(name = "Another name", resources = "{\"a\":2}")
        val acknowledged = typed.afterSaving(saved, row)
        assertEquals(typed.name, acknowledged.name)
        assertEquals(typed.resources, acknowledged.resources)
        assertEquals(true, acknowledged.hasLocalEdits)
    }

    @Test
    fun selectedPinSurvivesPublicationAndRequiresSuccessfulHistoryLoad() {
        val graph = WorkflowGraphEditor.empty
        val versions = listOf(WorkflowSnapshot(1, graph), WorkflowSnapshot(2, graph))
        val row = WorkflowRecord("one", "Review", 2, 2, graph, "active")
        val state = WorkflowsState(selected = row, versions = versions, chosenVersion = 1)
        assertEquals(1, versions.validPin(1, 2))
        assertEquals(2, versions.validPin(9, 2))
        assertEquals(2, versions.validPin(null, 8))
        assertEquals(null, emptyList<WorkflowSnapshot>().validPin(1, 2))
        assertEquals(true, state.hasPublishedPin)
        assertEquals(false, state.copy(versionLoad = WorkflowLoad.Failed).hasPublishedPin)
        assertEquals(false, state.copy(versionLoad = WorkflowLoad.Loading).hasPublishedPin)
        assertEquals(false, state.copy(chosenVersion = 3).hasPublishedPin)
        assertEquals("No archived workflows.", catalogEmptyText(WorkflowCatalog(filter = WorkflowStatusFilter.Archived)))
        assertEquals("No saved workflows match this search.", catalogEmptyText(WorkflowCatalog(query = "Missing")))
    }

    @Test
    fun filterChangesClearOpaqueCursorAndRowsWithoutDiscardingSearch() {
        val active = WorkflowCatalog(query = "release", nextCursor = "active-page")
        assertEquals(WorkflowStatusFilter.Active, active.filter)
        assertEquals(active, active.forSearch("release", WorkflowStatusFilter.Active))
        val archived = active.forSearch("release", WorkflowStatusFilter.Archived)
        assertEquals(null, archived.nextCursor)
        assertEquals("release", archived.query)
        val row = WorkflowRecord("one", "Release", 2, 1, JsonObject(emptyMap()), "archived")
        val page = archived.withPage(WorkflowPage(listOf(row), "archived-page"), false)
        val all = page.forSearch("release", WorkflowStatusFilter.All)
        assertEquals(emptyList<WorkflowRecord>(), all.records)
        assertEquals(null, all.nextCursor)
        assertEquals(null, all.filter.queryValue)
        assertEquals(true, row.archived)
    }

    @Test
    fun nextPageDeduplicatesAndChangingQueryReplacesRowsAndCursor() {
        fun row(id: String) = WorkflowRecord(id, id, 1, null, JsonObject(emptyMap()), "active")
        val initial = WorkflowCatalog("release").withPage(WorkflowPage(listOf(row("one")), "opaque"), false)
        val more = initial.withPage(WorkflowPage(listOf(row("one"), row("two")), null), true)
        assertEquals(listOf("one", "two"), more.records.map { it.id })
        assertEquals(null, more.nextCursor)
        val changed = more.copy(query = "review").withPage(WorkflowPage(listOf(row("three")), "next"), false)
        assertEquals(listOf("three"), changed.records.map { it.id })
        assertEquals("next", changed.nextCursor)
    }
}
