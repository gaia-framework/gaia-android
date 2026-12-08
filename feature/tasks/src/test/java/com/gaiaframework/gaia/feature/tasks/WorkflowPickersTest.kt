package com.gaiaframework.gaia.feature.tasks

import androidx.compose.ui.geometry.Offset
import com.gaiaframework.gaia.core.model.WorkflowPage
import com.gaiaframework.gaia.core.model.WorkflowRecord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkflowPickersTest {
    private val empty = JsonObject(emptyMap())

    @Test fun deviceChangeKeepsOnlyAnAdvertisedAction() {
        val node = Json.parseToJsonElement("""{"deviceId":"a","action":"ring","arguments":{"volume":2}}""").jsonObject
        val compatible = selectWorkflowDevice(node, WorkflowResourceChoice("b", "Desk", listOf("ring")))
        val incompatible = selectWorkflowDevice(node, WorkflowResourceChoice("c", "Display", listOf("show")))

        assertEquals(JsonPrimitive("ring"), compatible["action"])
        assertEquals(JsonPrimitive("c"), incompatible["deviceId"])
        assertEquals(JsonPrimitive(""), incompatible["action"])
        assertEquals(node["arguments"], incompatible["arguments"])
        assertEquals(node, selectWorkflowDevice(node, WorkflowResourceChoice("a", "Original")))
    }

    private fun row(
        id: String,
        project: String? = null,
        status: String = "active",
        version: Int? = 1,
    ) = WorkflowRecord(id, "Child " + id, 1, version, empty, status, projectId = project)

    @Test fun pagedChildrenStayInTheParentScopeAndKeepOnlyLivePinTargets() {
        val page =
            WorkflowPage(
                listOf(
                    row("parent"),
                    row("first"),
                    row("draft", version = null),
                    row("archived", status = "archived"),
                    row("project", project = "p"),
                ),
                "next",
            )
        val first = ChildPage().append(page, null, "parent")
        assertEquals(listOf("first"), first.choices.map { it.id })
        assertEquals("next", first.more)
        assertEquals(
            listOf(
                "first",
                "second",
            ),
            first.append(WorkflowPage(listOf(row("first"), row("second")), null), null, "parent").choices.map {
                it.id
            },
        )
        assertEquals(listOf("project"), ChildPage().append(page, "p", "parent").choices.map { it.id })
    }

    @Test fun changingOneBranchPinRetainsEveryOtherField() {
        val branch =
            Json
                .parseToJsonElement(
                    """{"id":"a","workflowId":"legacy","version":3,"input":{"literal":{"ok":true}},"future":[1]}""",
                ).jsonObject
        val branches = JsonArray(listOf(branch, empty))
        val replaced = replaceBranch(branches, 0, pinChild(branch, "new-id", 1))
        assertEquals(branch - "version" - "workflowId", replaced[0].jsonObject - "version" - "workflowId")
        assertEquals(empty, replaced[1])
        assertEquals("3", branch.getValue("version").toString())
    }

    @Test fun portsFollowTheTargetOnAllFourSides() {
        val origin = Offset.Zero

        fun route(
            x: Float,
            y: Float,
        ) = edgePorts(origin, Offset(x, y), 100f, 50f)
        assertEquals(Offset(100f, 25f), route(200f, 10f).start)
        assertEquals(Offset(0f, 25f), route(-200f, 0f).start)
        assertEquals(Offset(50f, 50f), route(0f, 180f).start)
        assertEquals(Offset(50f, -130f), route(0f, -180f).end)
    }

    @Test fun movingAnImportedNodeKeepsSignedCoordinatesAndPresentationMetadata() {
        val raw = """{"entry":"a","nodes":[{"id":"a","kind":"output"}],"edges":[],"layout":{"a":{"x":-300,"y":-125,"labelSide":"left"}}}"""
        val graph = Json.parseToJsonElement(raw).jsonObject
        assertEquals(
            GraphPoint(-300f, -125f),
            WorkflowGraphLayout
                .diagram(graph)
                .nodes
                .single()
                .position,
        )
        val moved = WorkflowGraphLayout.move(graph, "a", GraphPoint(-345f, -172f))
        assertEquals(
            GraphPoint(-345f, -172f),
            WorkflowGraphLayout
                .diagram(moved)
                .nodes
                .single()
                .position,
        )
        val saved =
            moved
                .getValue("layout")
                .jsonObject
                .getValue("a")
                .jsonObject
        assertEquals(
            graph
                .getValue("layout")
                .jsonObject
                .getValue("a")
                .jsonObject["labelSide"],
            saved["labelSide"],
        )
    }

    @Test fun offlineDevicesAndSameProjectWatchersRemainEligible() {
        org.junit.Assert.assertTrue(workflowDeviceAvailable(true, "offline", null))
        org.junit.Assert.assertFalse(workflowDeviceAvailable(true, "connected", "2026-12-06"))
        org.junit.Assert.assertFalse(workflowDeviceAvailable(true, "revoked", null))
        org.junit.Assert.assertFalse(workflowDeviceAvailable(false, "online", null))
        org.junit.Assert.assertTrue(workflowWatcherVisible(null, null, null))
        org.junit.Assert.assertTrue(workflowWatcherVisible("p", null, "p"))
        org.junit.Assert.assertFalse(workflowWatcherVisible("p", null, null))
        org.junit.Assert.assertFalse(workflowWatcherVisible(null, "device_rule", null))
    }
}
