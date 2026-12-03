package com.gaiaframework.gaia.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownPreviewTest {
    @Test fun `formatting becomes readable notification text`() {
        val preview = MarkdownPreview.text("## Result\n\nThe answer is **42**, and *ready*.\nNext line.")
        assertTrue(preview.startsWith("Result\n"))
        assertTrue(preview.contains("The answer is 42, and ready."))
        assertTrue(preview.contains("\nNext line."))
        assertFalse(preview.contains("**"))
        assertFalse(preview.contains("##"))
    }

    @Test fun `links keep their label and code keeps punctuation`() {
        val preview = MarkdownPreview.text("[Guide](https://example.test/guide)\n\n```kotlin\na*b && x<y\n```")
        assertTrue(preview.contains("Guide"))
        assertTrue(preview.contains("a*b && x<y"))
        assertFalse(preview.contains("```"))
        assertFalse(preview.contains("[Guide]"))
    }

    @Test fun `tables keep readable cells and rows without markdown delimiters`() {
        val source = "| Name | Value |\n| --- | --- |\n| **Result** | `42` |\n| Literal | a\\|b |"
        val preview = MarkdownPreview.text(source)
        assertEquals("Name · Value\nResult · \"42\"\nLiteral · a|b", preview)
        assertFalse(preview.contains("---"))
        assertTrue(source.contains("**Result**"))
    }

    @Test fun `escaped literal markers are preserved`() {
        assertEquals("Literal **42**", MarkdownPreview.text("Literal \\*\\*42\\*\\*"))
    }

    @Test fun `empty text remains empty and source is unchanged`() {
        assertEquals("", MarkdownPreview.text(""))
        val source = "**42**"
        assertEquals("42", MarkdownPreview.text(source))
        assertEquals("**42**", source)
    }
}
