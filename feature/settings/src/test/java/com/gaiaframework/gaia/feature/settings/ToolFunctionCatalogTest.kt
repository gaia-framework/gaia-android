package com.gaiaframework.gaia.feature.settings

import com.gaiaframework.gaia.core.model.ToolFunction
import org.junit.Assert.assertEquals
import org.junit.Test

class ToolFunctionCatalogTest {
    private val tools =
        listOf(
            ToolFunction("workspace_execute", "Run a command in a retained environment", "Workspace"),
            ToolFunction("workspace_create", "Create an environment", "Workspace"),
            ToolFunction("calculate", "Multiply numbers", "Calculator"),
        )

    @Test fun `search includes descriptions groups and friendly names without changing group counts`() {
        val group = toolFunctionGroups(tools + tools.first(), listOf("workspace_create", "retired"), "retained", false).single()
        assertEquals("Workspace", group.id)
        assertEquals(listOf("workspace_execute"), group.functions.map { it.name })
        assertEquals(1, group.selectedCount)
        assertEquals(2, group.totalCount)
        assertEquals(2, toolFunctionGroups(tools, emptyList(), "workspace", false).single().functions.size)
        assertEquals(
            "generate_image",
            toolFunctionGroups(listOf(ToolFunction("generate_image", "", "Images")), emptyList(), "Image generation", false)
                .single()
                .functions
                .single()
                .name,
        )
    }

    @Test fun `selected filter and search intersect while keeping unavailable selections separate`() {
        val selected = listOf("workspace_create", "old_function", "old_function")
        assertEquals(
            listOf("workspace_create"),
            toolFunctionGroups(tools, selected, "environment", true).single().functions.map { it.name },
        )
        assertEquals(emptyList<ToolFunctionGroup>(), toolFunctionGroups(tools, selected, "multiply", true))
        assertEquals(listOf("old_function"), unavailableToolFunctions(tools, selected, "OLD"))
        assertEquals(emptyList<String>(), unavailableToolFunctions(tools, selected, "other"))
        assertEquals(3, selected.size)
    }

    @Test fun `failed or empty discovery retains all saved IDs with stable groups and ordering`() {
        val selected = listOf("z", "a")
        assertEquals(listOf("a", "z"), unavailableToolFunctions(emptyList(), selected, ""))
        assertEquals(listOf("Calculator", "Workspace"), toolFunctionGroups(tools, selected, "", false).map { it.id })
        assertEquals(
            listOf("workspace_create", "workspace_execute"),
            toolFunctionGroups(tools, selected, "", false).last().functions.map {
                it.name
            },
        )
    }

    @Test fun `readable names preserve exact identifiers and participate in search`() {
        val functions = listOf(ToolFunction("get_device_status", "Inspect a device", "connectedDevice"))
        assertEquals("Connected device", toolGroupLabel("connectedDevice"))
        assertEquals("Get device status", toolLabel("get_device_status"))
        assertEquals("GitHub", toolGroupLabel("github"))
        assertEquals(
            "get_device_status",
            toolFunctionGroups(functions, emptyList(), "connected device", false)
                .single()
                .functions
                .single()
                .name,
        )
    }
}
