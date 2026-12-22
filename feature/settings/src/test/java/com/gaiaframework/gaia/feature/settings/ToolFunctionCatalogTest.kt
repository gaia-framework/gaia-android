package com.gaiaframework.gaia.feature.settings

import com.gaiaframework.gaia.core.model.ToolFunction
import org.junit.Assert.assertEquals
import org.junit.Test

class ToolFunctionCatalogTest {
    @Test
    fun deskShortcutShowsOnlyOfferedMailAndDeskToolsWithoutSelectingThem() {
        val names =
            listOf(
                "prepare_desk_item",
                "prepare_desk_mail",
                "prepare_desk_action",
                "find_desk_items",
                "schedule_mail_briefing",
                "track_mail_reply",
                "list_mail_tracking",
                "cancel_mail_tracking",
                "gmail_send",
                "outlook_send",
            )
        val choices = (names + "outlook_calendar_create" + "remote_desktop").map { ToolFunction(it, "", "Integrations") }
        assertEquals("Desk", toolQueryText(null, DESK_TOOL_QUERY))
        val group = toolFunctionGroups(choices, listOf("gmail_send"), null, false, initialQuery = DESK_TOOL_QUERY).single()
        assertEquals(names.toSet(), group.functions.map { it.name }.toSet())
        assertEquals(1, group.selectedCount)
        assertEquals(choices.size, group.totalCount)
        val manual = toolFunctionGroups(choices, emptyList(), "Desk", false).single()
        assertEquals(names.toSet() + "remote_desktop", manual.functions.map { it.name }.toSet())
        val saved = listOf("old_desktop")
        assertEquals(emptyList<String>(), unavailableToolFunctions(choices, saved, null, DESK_TOOL_QUERY))
        assertEquals(saved, unavailableToolFunctions(choices, saved, "", DESK_TOOL_QUERY))
        assertEquals("Prepare or revise email", toolLabel("prepare_desk_mail"))
    }

    @Test
    fun typingDeskAfterClearingTheShortcutUsesRegularSearch() {
        val choices = listOf(ToolFunction("remote_desktop", "", "Computers"))
        val saved = listOf("old_desktop")

        for (typed in listOf("", "desk", "Desk")) {
            assertEquals(typed, toolQueryText(typed, DESK_TOOL_QUERY))
            val groups = toolFunctionGroups(choices, saved, typed, false, initialQuery = DESK_TOOL_QUERY)
            assertEquals(choices, groups.flatMap { it.functions })
            assertEquals(saved, unavailableToolFunctions(choices, saved, typed, DESK_TOOL_QUERY))
        }
    }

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
