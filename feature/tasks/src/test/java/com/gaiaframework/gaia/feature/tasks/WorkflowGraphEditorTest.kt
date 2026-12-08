package com.gaiaframework.gaia.feature.tasks

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WorkflowGraphEditorTest {
    @Test
    fun decisionInsertPreservesBothOutcomesAndSharedLayout() {
        val graph =
            WorkflowGraphEditor.parse(
                """{"schemaVersion":1,"entry":"done","nodes":[{"id":"done","kind":"output"}],"edges":[],
                    "layout":{"done":{"x":40,"y":35}}}""",
            )
        val step = WorkflowGraphEditor.node("decision")
        val result = WorkflowGraphEditor.insert(graph, step, "done")
        assertEquals(step["id"], result["entry"])
        assertEquals(graph.getValue("layout").jsonObject["done"], result.getValue("layout").jsonObject["done"])
        val edges = result.getValue("edges").jsonArray
        assertEquals(setOf(JsonPrimitive("approve"), JsonPrimitive("reject")), edges.map { it.jsonObject["outcome"] }.toSet())
        assertEquals(JsonPrimitive("done"), graph["entry"])
        assertFalse(graph == result)
    }
}
