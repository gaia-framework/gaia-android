package com.gaiaframework.gaia.feature.tasks

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.gaiaframework.gaia.core.model.WorkflowCapabilities
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowDiagramTest {
    @Test
    fun outlineStartsAtEntryAndKeepsDisconnectedStepsAndCyclesSafe() {
        val nodes = listOf("end", "unused", "start", "next").map { GraphNode(it, "transform", it, GraphPoint(0f, 0f)) }
        val links =
            listOf(
                GraphLink("a", "start", "success", "next"),
                GraphLink("b", "next", "success", "end"),
                GraphLink("c", "end", "success", "start"),
            )

        val ordered = WorkflowDiagram(nodes, links, "start").inRouteOrder()
        assertEquals(listOf("start", "next", "end", "unused"), ordered.map { it.id })
    }

    private val graph =
        WorkflowGraphEditor.parse(
            """{"schemaVersion":1,"entry":"first","nodes":[{"id":"first","kind":"timer","delayMs":20},{"id":"last","kind":"output"}],
           "edges":[{"id":"link","from":"first","outcome":"success","to":"last"}],
           "groups":[{"id":"stage","label":"Stage","nodeIds":["first"],"futureMetadata":"keep"}],
           "extension":{"keep":true}}""",
        )

    @Test fun decisionCardUsesPromptUnlessExplicitlyLabeled() {
        val step = WorkflowGraphEditor.node("decision")
        val draft = WorkflowGraphEditor.insert(WorkflowGraphEditor.empty, step, "result")
        val card = WorkflowGraphLayout.diagram(draft).nodes.single { it.kind == "decision" }
        assertEquals("Continue this workflow?", card.label)
        assertEquals(step["id"], JsonPrimitive(card.id))
        val labeled = JsonObject(step + ("label" to JsonPrimitive("Review stock")))
        val revised = WorkflowGraphEditor.insert(WorkflowGraphEditor.empty, labeled, "result")
        assertEquals(
            "Review stock",
            WorkflowGraphLayout
                .diagram(revised)
                .nodes
                .single { it.kind == "decision" }
                .label,
        )
    }

    @Test fun movementAndConnectionsKeepOtherAuthorsMetadata() {
        val auto = WorkflowGraphLayout.diagram(graph)
        assertTrue(
            auto.nodes
                .last()
                .position.x >
                auto.nodes
                    .first()
                    .position.x,
        )
        val moved = WorkflowGraphLayout.move(graph, "last", GraphPoint(-43f, 97f))
        assertEquals(
            GraphPoint(-43f, 97f),
            WorkflowGraphLayout
                .diagram(moved)
                .nodes
                .last()
                .position,
        )
        val relinked = WorkflowGraphLayout.link(moved, "first", "success", "last")
        assertEquals(1, relinked.getValue("edges").jsonArray.size)
        assertEquals(graph["extension"], relinked["extension"])
        assertEquals(graph["groups"], relinked["groups"])
    }

    @Test fun insertedStepUsesTheSavedTargetsCoordinateSpace() {
        val base = WorkflowGraphLayout.move(WorkflowGraphEditor.empty, "result", GraphPoint(45f, 30f))
        val graph = WorkflowGraphEditor.insert(base, WorkflowGraphEditor.node("timer"), "result")
        val positions = WorkflowGraphLayout.diagram(graph).nodes.associate { it.kind to it.position }
        assertEquals(45f, positions.getValue("output").x)
        assertTrue(positions.getValue("timer").x + 160f < positions.getValue("output").x)
    }

    @Test fun insertionKeepsArrangedNodesAndUsesAFreeLane() {
        val original = WorkflowGraphLayout.arrange(graph)
        val before = WorkflowGraphLayout.diagram(original).nodes
        val edited = WorkflowGraphEditor.insert(original, WorkflowGraphEditor.node("timer"), before.last().id)
        val after = WorkflowGraphLayout.diagram(edited).nodes
        assertEquals(before, after.take(before.size))
        assertTrue(before.none { it.position == after.last().position })
    }

    @Test fun movingTheFirstPhoneCardKeepsTheOtherCardsInPlace() {
        val displayed = WorkflowGraphLayout.diagram(graph, WorkflowOrientation.Down)
        val moved = WorkflowGraphLayout.move(graph, "first", GraphPoint(23f, 81f), displayed)
        val after = WorkflowGraphLayout.diagram(moved, WorkflowOrientation.Down)
        assertEquals(displayed.nodes.last().position, after.nodes.last().position)
        assertEquals(GraphPoint(23f, 81f), after.nodes.first().position)
    }

    @Test fun collapsingAndExpandingGroupsPreservesSemanticGraph() {
        val collapsed = setGroupCollapsed(graph, "stage", true)
        val groups = readWorkflowGroups(collapsed)
        val presentation = groupDiagram(WorkflowGraphLayout.diagram(collapsed), groups)
        val card = presentation.groupByCard.keys.single()
        assertEquals(card, presentation.diagram.entry)
        assertEquals(
            card,
            presentation.diagram.links
                .single()
                .from,
        )
        assertEquals(graph["edges"], collapsed["edges"])
        val expanded = setGroupCollapsed(collapsed, "stage", false)
        assertEquals(
            WorkflowGraphLayout.diagram(graph),
            groupDiagram(WorkflowGraphLayout.diagram(expanded), readWorkflowGroups(expanded)).diagram,
        )
        val removed = WorkflowGraphLayout.removeNode(expanded, "first")
        assertTrue(readWorkflowGroups(removed).single().nodeIds.isEmpty())
        assertEquals(
            JsonPrimitive("keep"),
            removed
                .getValue("groups")
                .jsonArray
                .single()
                .jsonObject["futureMetadata"],
        )
    }

    @Test fun futureSchemasAndUnknownNodesRemainInspectableWithoutEditing() {
        val caps = WorkflowCapabilities(listOf("native"), "native", listOf("timer", "output"))
        assertTrue(caps.recognizes(graph))
        assertFalse(caps.recognizes(JsonObject(graph + ("schemaVersion" to JsonPrimitive(2)))))
        val future = WorkflowGraphEditor.parse(WorkflowGraphEditor.show(graph).replace("\"timer\"", "\"futureStep\""))
        assertFalse(caps.recognizes(future))
        assertEquals(
            "futureStep",
            WorkflowGraphLayout
                .diagram(future)
                .nodes
                .first()
                .kind,
        )
        assertFalse(caps.copy(nodeKinds = listOf("output")).recognizes(graph))
    }

    @Test fun arrangeRanksReconvergentBranchesAfterEveryParent() {
        val links =
            listOf(
                GraphLink("short", "first", "true", "finish"),
                GraphLink("long", "first", "false", "middle"),
                GraphLink("next", "middle", "success", "last"),
                GraphLink("exit", "last", "success", "finish"),
            )
        val points = workflowPositions(listOf("finish", "first", "middle", "last"), links, "first")
        assertTrue(points.getValue("finish").x > points.getValue("last").x)
        val moved = WorkflowGraphLayout.move(graph, "first", GraphPoint(-80f, 90f))
        val arranged = WorkflowGraphLayout.arrange(moved)
        assertEquals(graph["nodes"], arranged["nodes"])
        assertEquals(graph["edges"], arranged["edges"])
        assertEquals(graph["groups"], arranged["groups"])
    }

    @Test fun orthogonalRouteBypassesBlockingCardAndFindsGroupMembers() {
        val rect =
            androidx.compose.ui.geometry
                .Rect(80f, 10f, 200f, 90f)
        val route =
            orthogonalRoute(
                androidx.compose.ui.geometry
                    .Offset(0f, 50f),
                androidx.compose.ui.geometry
                    .Offset(300f, 50f),
                WorkflowWireObstacles(listOf(rect)),
            )
        assertTrue(route.size > 2)
        for ((a, b) in route.zipWithNext()) {
            assertTrue(a.x == b.x || a.y == b.y)
            assertFalse("Route crosses card between " + a + " and " + b, crossesInterior(a, b, rect))
        }
        val result = workflowOutline(WorkflowGraphLayout.diagram(graph), readWorkflowGroups(graph)).matchingOutline("stage")
        assertEquals(listOf("first"), result.map { it.node.id })
        assertTrue(result.single().routes.contains("success → last"))
    }

    @Test fun arrowFollowsTheFinalNonzeroSegmentOfARoutedPath() {
        val corner = Offset(60f, 20f)
        val tip = Offset(60f, 9f)
        assertEquals(Offset(0f, -1f), arrivalDirection(listOf(Offset.Zero, corner, tip, tip)))
        assertEquals(null, arrivalDirection(listOf(tip, tip)))
    }

    @Test fun tightConnectionsStayOutsideTheCardsAndOverlappingPortsAreHidden() {
        val start = Offset(224f, 78f)
        val end = Offset(230f, 31f)
        val cards = listOf(Rect(0f, 0f, 224f, 100f), Rect(230f, 0f, 454f, 100f))
        val obstacles = WorkflowWireObstacles(cards)
        val path = wirePoints(start, end, Offset(1f, 0f), obstacles, WorkflowWireObstacles(cards.map { it.inflate(7f) }))

        assertEquals(start, path.first())
        assertEquals(end, path.last())
        assertTrue(path.zipWithNext().none { (a, b) -> cards.any { crossesInterior(a, b, it) } })
        assertTrue(orthogonalRoute(Offset(10f, 10f), end, obstacles).isEmpty())
    }

    @Test fun connectionsDetourAcrossAStaggeredLayout() {
        val boxes =
            List(256) { index ->
                val x = index * 260f
                val y = index * 3f
                Rect(x, y, x + 220f, y + 100f)
            }
        val obstacles = WorkflowWireObstacles(boxes)
        for ((index, card) in boxes.withIndex()) {
            val start = Offset(card.left - 14f, card.center.y)
            val end = Offset(card.right + 14f, card.center.y)
            val route = orthogonalRoute(start, end, obstacles)
            assertEquals(start, route.first())
            assertEquals(end, route.last())
            assertTrue(
                "Route crosses card on connection $index",
                route.zipWithNext().none { (a, b) ->
                    boxes.any { crossesInterior(a, b, it) }
                },
            )
        }
    }

    private fun crossesInterior(
        a: androidx.compose.ui.geometry.Offset,
        b: androidx.compose.ui.geometry.Offset,
        rect: androidx.compose.ui.geometry.Rect,
    ): Boolean =
        if (a.x == b.x) {
            a.x > rect.left && a.x < rect.right && minOf(a.y, b.y) < rect.bottom && maxOf(a.y, b.y) > rect.top
        } else {
            a.y > rect.top && a.y < rect.bottom && minOf(a.x, b.x) < rect.right && maxOf(a.x, b.x) > rect.left
        }

    @Test fun diffsUseStableStepIdsAndIdentifyResourceBindingChanges() {
        val moved = WorkflowGraphLayout.move(graph, "first", GraphPoint(10f, 20f))
        assertTrue(workflowDifferences(graph, moved).any { it.endsWith(".layout") })
        val updated = WorkflowGraphEditor.parse(WorkflowGraphEditor.show(graph).replace("20", "21"))
        assertEquals(listOf("Changed Definition.nodes.first.delayMs"), workflowDifferences(graph, updated))
    }
}
