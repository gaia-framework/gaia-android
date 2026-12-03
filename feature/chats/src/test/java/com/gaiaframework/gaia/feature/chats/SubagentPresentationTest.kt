package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.normalizeSubagentName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentPresentationTest {
    private val worker = Subagent("worker", "parent", "parent", "private", "open", 1)

    @Test
    fun `known names retain only matching identities and valid server names remain authoritative`() {
        val named = worker.copy(name = "Original reviewer")
        assertEquals("Original reviewer", worker.retainingKnownContext(named).name)
        assertEquals("Server name", worker.copy(name = "Server name").retainingKnownContext(named).name)
        assertNull(worker.copy(id = "different").retainingKnownContext(named).name)
        assertNull(worker.copy(conversationId = "different").retainingKnownContext(named).name)
    }

    @Test
    fun `persistent name stays primary when assignment changes and legacy titles do not repeat`() {
        val named = worker.copy(name = "Database reviewer", task = "Review indexes. Preserve full context.")
        assertEquals("Database reviewer", subagentDisplayName(named, "Subagent 1"))
        assertEquals("Review indexes.", subagentTaskSubtitle(named, "Subagent 1"))
        val reused = named.copy(task = "Check query plans.")
        assertEquals("Database reviewer", subagentDisplayName(reused, "Subagent 1"))
        assertEquals("Check query plans.", subagentTaskSubtitle(reused, "Subagent 1"))
        assertEquals("Review indexes.", subagentDisplayName(named.copy(name = null), "Subagent 1"))
        assertNull(subagentTaskSubtitle(named.copy(name = null), "Subagent 1"))
        assertNull(subagentTaskSubtitle(named.copy(name = "Review indexes."), "Subagent 1"))
        assertEquals("Subagent 1", subagentDisplayName(worker.copy(name = "  "), "Subagent 1"))
    }

    @Test
    fun `new worker names use trimmed UTF16 length and reject control or line separators`() {
        assertTrue(validSubagentName("  Database reviewer  "))
        assertTrue(validSubagentName("\uFEFFDatabase reviewer\uFEFF"))
        assertEquals("Database reviewer", normalizeSubagentName("\uFEFF Database reviewer \uFEFF"))
        assertFalse(validSubagentName("Database reviewer\u0085"))
        assertFalse(validSubagentName("\u001CReviewer"))
        assertFalse(validSubagentName("\uFEFF"))
        assertTrue(validSubagentName("x".repeat(80)))
        assertTrue(validSubagentName("\uD83D\uDE00".repeat(40)))
        assertFalse(validSubagentName("x".repeat(81)))
        assertFalse(validSubagentName("\uD83D\uDE00".repeat(41)))
        assertFalse(validSubagentName("  "))
        listOf('\n', '\r', '\t', '\u0000', '\u0085', '\u2028', '\u2029').forEach {
            assertFalse(validSubagentName("First${it}second"))
        }
    }

    @Test
    fun `detail assignment remains complete before a child message exists`() {
        val original = "Initial queued assignment. " + "Preserve this exact detail. ".repeat(50)
        assertEquals(original, fullSubagentAssignment(original.take(240), emptyList(), original))
        val message = ConversationMessage("first", 0, "user", null, listOf(RunContent("text", "Transcript fallback")), null, "child")
        assertEquals(original, fullSubagentAssignment("preview", listOf(message), original))
    }

    @Test
    fun `latest preview renders plain inline text and preserves literal punctuation`() {
        val original = "Verified **5,800** in `report.json`. Quantity 3*4; file_name."
        assertEquals("Verified 5,800 in \"report.json\". Quantity 3*4; file_name.", plainSubagentPreview(original))
        assertTrue(plainSubagentPreview("Long result ".repeat(300)).length <= 240)
    }

    @Test
    fun `full assignment prefers all original text blocks and keeps later instructions separate`() {
        val original = "Original assignment." + "x".repeat(1100)
        val messages =
            listOf(
                ConversationMessage(
                    "original",
                    0,
                    "user",
                    null,
                    listOf(RunContent("text", original), RunContent("text", "Second block")),
                    null,
                    "child",
                ),
                ConversationMessage("later", 1, "user", null, listOf(RunContent("text", "Later follow-up")), null, "child"),
            )
        assertEquals("$original\n\nSecond block", fullSubagentAssignment("Overview preview", messages))
        assertEquals("Overview preview", fullSubagentAssignment("Overview preview", emptyList()))
    }

    @Test
    fun `summary title uses the first sentence while full assignment remains unchanged`() {
        val assignment = "Review the native layout.\nPreserve complete context, history and frozen instructions."
        assertEquals("Review the native layout.", subagentTaskTitle(assignment, "Subagent 1"))
    }

    @Test
    fun `decimal model names stay intact and oversized titles are bounded`() {
        assertEquals("Check GPT 6.1 behavior.", subagentTaskTitle("Check GPT 6.1 behavior. Then verify history.", "Subagent 1"))
        assertTrue(subagentTaskTitle("Long assignment ".repeat(40), "Subagent 1").length <= 105)
        assertEquals("Subagent 1", subagentTaskTitle(null, "Subagent 1"))
    }
}
