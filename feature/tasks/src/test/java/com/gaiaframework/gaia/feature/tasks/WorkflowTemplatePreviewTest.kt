package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private val team = """{"id":"owner","label":"Review · teamId","type":"string","path":["nodes","0","teamId"]}"""
    private val revision = """{"id":"version","label":"Review · teamRevision","type":"number","path":["nodes","0","teamRevision"]}"""

    @Test fun importTeamsPinByPathAndClearBothFieldsWhenProjectChanges() {
        val preview = previewWorkflowTemplate(template("$revision,$slot,$team")).getOrThrow()
        assertEquals(listOf("slot-1", "owner"), preview.fields.map { it.id })
        val (id, version) = preview.teamRevisions.entries.single()
        val values = TemplateValues()
        val preset = AgentTeamPreset("review", "Review", emptyList(), 3, projectId = "A")
        val catalog = AgentTeamCatalog(true, presets = listOf(preset), coordinationVersion = 2)
        values.update(preview.fields.first(), "Check the report")
        values.pin(id, version, preset)
        assertFalse(preview.readyToImport(values, catalog))
        values.chooseProject(preview, "A")
        assertEquals(setOf("slot-1"), values.bindings.keys)
        values.pin(id, version, preset)
        assertEquals(JsonPrimitive(3), values.bindings["version"])
        assertTrue(preview.readyToImport(values, catalog))
        assertFalse(preview.readyToImport(values, catalog.copy(presets = listOf(preset.copy(revision = 4)))))
        values.chooseProject(preview, "B")
        assertEquals(setOf("slot-1"), values.bindings.keys)
        val global = preset.copy(projectId = null)
        values.pin(id, version, global)
        assertTrue(preview.readyToImport(values, catalog.copy(presets = listOf(global))))
    }

    @Test fun revisionSlotsNeverAppearAsRawFieldsOnAnotherPage() {
        val other = (1..7).joinToString(",") { slot.replace("slot-1", "slot-$it") }
        val preview = previewWorkflowTemplate(template("$team,$other,$revision")).getOrThrow()
        assertEquals(8, preview.fields.size)
        assertEquals("version", preview.teamRevisions.getValue(preview.fields.first()).id)
        assertFalse(preview.fields.any { it.id == "version" })
    }

    @Test fun importCannotPairDifferentStepsOrInvalidTeamFields() {
        for (invalid in listOf(
            team,
            revision,
            "$team," + revision.replace("\"0\"", "\"1\""),
            "$team," + revision.replace("number", "string"),
        )) {
            assertTrue(previewWorkflowTemplate(template(invalid)).isFailure)
        }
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
