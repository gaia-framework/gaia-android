package com.gaiaframework.gaia.feature.tasks

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CanvasConnectionTest {
    private val graph =
        WorkflowGraphEditor.parse(
            """{"entry":"gate","nodes":[{"id":"gate","kind":"decision","timeoutMs":100},
                {"id":"first","kind":"output"},{"id":"next","kind":"output"}],
                "edges":[{"id":"existing","from":"gate","outcome":"timeout","to":"first","metadata":"keep"}]}""",
        )

    private fun pending() = CanvasConnection("workflow-a").apply { begin("gate", "timeout") }

    @Test
    fun removingTheSourceOrItsOutcomeCancelsTheConnection() {
        val remaining = WorkflowGraphLayout.removeNode(graph, "gate")
        val connection = pending()
        assertNull(connection.complete("workflow-a", remaining, "next", true))
        assertNull(connection.port)

        val changed = WorkflowGraphEditor.parse(WorkflowGraphEditor.show(graph).replace("\"timeoutMs\"", "\"previousTimeout\""))
        val timeout = pending()
        timeout.reconcile("workflow-a", changed, true)
        assertNull(timeout.port)
    }

    @Test
    fun aDifferentWorkflowWithTheSameNodeIdsAndAnArchivedDraftCannotBeRewired() {
        val switched = pending()
        assertNull(switched.complete("workflow-b", graph, "next", true))
        assertNull(switched.port)
        val archived = pending()
        assertNull(archived.complete("workflow-a", graph, "next", false))
        assertNull(archived.port)
    }

    @Test
    fun onlyAnExistingDistinctDestinationCompletesAPendingConnection() {
        val connection = pending()
        assertNull(connection.complete("workflow-a", graph, "gate", true))
        assertNull(connection.complete("workflow-a", graph, "missing", true))
        assertNotNull(connection.port)
        val result = requireNotNull(connection.complete("workflow-a", graph, "next", true))
        val edge =
            result
                .getValue("edges")
                .jsonArray
                .single()
                .jsonObject
        assertEquals(JsonPrimitive("next"), edge["to"])
        assertEquals(JsonPrimitive("existing"), edge["id"])
        assertEquals(JsonPrimitive("keep"), edge["metadata"])
        assertNull(connection.port)
    }
}
