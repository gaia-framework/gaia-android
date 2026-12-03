package com.gaiaframework.gaia.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PromptTemplateSyntaxTest {
    @Test
    fun `references render in place and preserve surrounding text`() {
        val template = "Explain {{topic}} in a {{ tone }} style."

        assertEquals(listOf("topic", "tone"), PromptTemplateSyntax.variables(template))
        assertEquals(
            "Explain Android in a concise style.",
            PromptTemplateSyntax.render(template, mapOf("topic" to "Android", "tone" to "concise")),
        )
        assertNull(PromptTemplateSyntax.firstInvalidVariableName(template))
    }

    @Test
    fun `invalid variable names are reported without converting them to references`() {
        val template = "Hello {{Display Name}}"

        assertEquals("Display Name", PromptTemplateSyntax.firstInvalidVariableName(template))
        assertEquals(emptyList<String>(), PromptTemplateSyntax.variables(template))
    }
}
