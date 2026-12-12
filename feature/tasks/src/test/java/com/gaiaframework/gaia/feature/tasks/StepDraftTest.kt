package com.gaiaframework.gaia.feature.tasks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StepDraftTest {
    @Test fun invalidStepStaysOpenUntilCorrectedAndApplied() {
        val node = WorkflowGraphEditor.parse("""{"id":"review","label":"Review"}""")
        val draft = StepDraft(node)
        var applied = node
        draft.toggle()
        draft.advanced = true
        draft.raw = "{"

        draft.applyChanges { applied = it }

        assertTrue(draft.open)
        assertTrue(draft.advanced)
        assertTrue(draft.error.isNotBlank())
        assertEquals("{", draft.raw)
        assertEquals(node, applied)

        draft.raw = """{"id":"review","label":"Final review"}"""
        val replacement = WorkflowGraphEditor.parse(draft.raw)
        draft.applyChanges { applied = it }
        assertEquals(replacement, applied)
        assertFalse(draft.open)
        assertTrue(draft.error.isEmpty())
    }

    @Test fun explicitlyClosingTheStepEditorDiscardsUnappliedChanges() {
        val node = WorkflowGraphEditor.parse("""{"id":"start"}""")
        val draft = StepDraft(node)
        draft.toggle()
        draft.raw = "{}"
        draft.toggle()

        draft.toggle()
        assertEquals(node, WorkflowGraphEditor.parse(draft.raw))
        assertFalse(draft.advanced)
    }
}
