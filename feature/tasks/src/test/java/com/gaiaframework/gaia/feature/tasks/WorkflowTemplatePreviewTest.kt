package com.gaiaframework.gaia.feature.tasks

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowTemplatePreviewTest {
    private val slot = """{"id":"slot-1","label":"Review · prompt","type":"string","path":["nodes","0","prompt"]}"""

    private fun template(slots: String) =
        """{
            "format":"gaia.workflow.template",
            "formatVersion":1,
            "name":"Review",
            "definition":{"nodes":[{"id":"review"},{"id":"output"}]},
            "slots":[$slots]
        }"""

    @Test fun createsAPreviewWithoutBindingAnyValues() {
        val preview = previewWorkflowTemplate(template(slot)).getOrThrow()
        assertEquals("Review", preview.name)
        assertEquals(2, preview.steps)
        assertEquals("Review · prompt", preview.slots.single().label)
        assertTrue(previewWorkflowTemplate(template("")).getOrThrow().slots.isEmpty())
    }

    @Test fun malformedDuplicateAndOversizedSlotsCannotCrashTheEditor() {
        val tooMany = (1..513).joinToString(",") { slot.replace("slot-1", "slot-$it") }
        for (invalid in listOf("{}", "null", "$slot,$slot", slot.replace("string", "unsupported"), tooMany)) {
            assertTrue(previewWorkflowTemplate(template(invalid)).isFailure)
        }
        assertTrue(previewWorkflowTemplate("not JSON").isFailure)
        assertTrue(previewWorkflowTemplate(template(slot).replace("gaia.workflow.template", "unrelated")).isFailure)
    }

    @Test fun replacementsPreserveJsonTypesAndRejectInvalidVersions() {
        val text = TemplateSlot("slot-1", "Prompt", "string")
        assertEquals(JsonPrimitive("true"), text.parse("true"))
        assertNull(text.parse(" "))

        val json = text.copy(type = "json")
        assertEquals(JsonPrimitive(true), json.parse("true"))
        assertEquals(JsonNull, json.parse("null"))
        assertNull(json.parse("{"))

        val version = text.copy(type = "number")
        assertEquals(JsonPrimitive(42), version.parse("42"))
        for (invalid in listOf("0", "-1", "1.25", "9007199254740992")) {
            assertNull(version.parse(invalid))
        }
    }
}
