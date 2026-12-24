package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PatchTest {
    @Test
    fun onlySidesWithSourceLinesUseGutters() {
        fun columns(diff: String) = CodeReview("r", diff).patches().single().gutters()
        assertEquals(listOf("\n1\n2"), columns("@@ -0,0 +1,2 @@\n+first\n+second"))
        assertEquals(listOf("\n1\n2"), columns("@@ -1,2 +0,0 @@\n-first\n-second"))
        assertEquals(listOf("\n5\n6\n\n\n", "\n5\n\n6\n\n55"), columns("@@ -5,2 +5,2 @@\n same\n-old\n+new\n@@ -0,0 +55 @@\n+last"))
        assertEquals(emptyList<String>(), columns("Binary files differ"))
    }

    @Test
    fun structuredViewHidesOnlyDuplicateHeaders() {
        val raw = """diff --git a/a b/a
index 123..456 100644
--- a/a
+++ b/a
@@ -1 +1 @@
--- removed
+++ added"""
        val patch = CodeReview("r", raw, files = listOf(CodeFile("a", "M"))).patches().single()
        assertEquals(listOf("@@ -1 +1 @@", "--- removed", "+++ added"), patch.displayLines().map { it.text })
        val legacy = CodeReview("r", raw).patches().single()
        assertEquals("a", legacy.header)
        assertNull(legacy.file)
        assertEquals(patch.displayLines(), legacy.displayLines())
        val ambiguous = CodeReview("r", raw.replace("+++ b/a", "+++ b/other")).patches().single()
        assertEquals(ambiguous.lines, ambiguous.displayLines())
    }

    @Test
    fun unstagedDiffTracksBothSidesIncludingMultipleHunksAndOmissions() {
        val raw = """diff --git a/b c b/b c
--- a/b c
+++ b/b c
@@ -3,2 +4,2 @@ heading
 same
-old
+new
@@ -0,0 +16 @@
+newer
diff --git a/drop b/drop
Binary files differ"""
        val parsed = CodeReview("r", raw, files = listOf(CodeFile("b c", "M"), CodeFile("drop", "D"), CodeFile("extra", "A"))).patches()
        assertEquals(listOf("b c", "drop", "extra"), parsed.map { it.header })
        assertEquals(PatchLine(" same", 3, 4), parsed.first().lines[4])
        assertEquals(PatchLine("-old", 4, null), parsed.first().lines[5])
        assertEquals(PatchLine("+new", null, 5), parsed.first().lines[6])
        assertEquals(
            16,
            parsed
                .first()
                .lines
                .last()
                .new,
        )
        assertNull(parsed[1].lines.last().old)
        assertEquals(0, parsed[2].lines.size)
    }

    @Test
    fun scopeAndProjectChangesCarryTheSelectedVersion() =
        runTest {
            val client =
                CodeClient { path, body ->
                    if (body == null) {
                        assertEquals("code/sessions/a%20b/diff?scope=last", path)
                        CodeReply(200, """{"diff":"","revision":"last"}""")
                    } else {
                        assertEquals("code/projects", path)
                        assertEquals("""{"version":2,"action":"assign","sessionId":"a b","projectId":null}""", body)
                        CodeReply(200, """{"version":3,"projects":[],"items":[]}""")
                    }
                }
            assertEquals("last", client.review("a b", ReviewScope.LAST).revision)
            assertEquals(3L, client.changeProjects(2, ProjectChange.Assign("a b", null)).version)
        }

    @Test
    fun defaultModelIsOmittedAndExplicitModelTravelsWithTheTask() =
        runTest {
            val inputs = mutableListOf<String>()
            val api =
                CodeClient { _, body ->
                    inputs += requireNotNull(body)
                    CodeReply(
                        200,
                        """{"id":"s","title":"title","repository":"repo","branch":"main",
                "host":"test","model":"sample","state":"review","version":1,"updatedAt":"now"}""",
                    )
                }
            api.submit(CodeCommand.Start("lab", "Task"))
            api.submit(CodeCommand.Start("lab", "Task", "sample"))
            assertEquals(false, inputs.first().contains("model"))
            assertEquals(true, inputs.last().contains("\"model\":\"sample\""))
        }
}
