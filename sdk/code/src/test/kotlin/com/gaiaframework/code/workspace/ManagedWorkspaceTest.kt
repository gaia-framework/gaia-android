package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagedWorkspaceTest {
    private val extension = CodeExtension("phone", "t", "Phone", "approved", "image", "check")
    private val target = CodeTarget("t", "App", "topic", "Lab", interactive = true)
    private val access =
        CodeCapabilities(
            enabled = true,
            version = 1,
            canReview = true,
            interactive = true,
            targets = listOf(target),
            ranges = true,
            mergePreview = true,
            routines = true,
            extensions = listOf(extension),
        )
    private val task =
        CodeSession(
            "a",
            "Task",
            "App",
            "topic",
            "Lab",
            "m",
            "review",
            4,
            "now",
            targetId = "t",
            review = CodeReview("tip", "patch", base = "base"),
            checkpoints = listOf("tip", "middle"),
        )
    private var payload = ""

    @Test fun comparesOnlySavedRevisionsAndChecksResponse() =
        runTest {
            val client =
                CodeClient { path, _ ->
                    payload = path
                    CodeReply(200, """{"base":"base","revision":"tip","diff":"ok"}""")
                }
            val range = RevisionRange("base", "tip")
            assertEquals("ok", client.range(task, access, range).diff)
            assertEquals("code/sessions/a/diff?scope=range&from=base&to=tip", payload)
            assertFalse(range.available(task, access.copy(targets = listOf(target.copy(local = true)))))
            assertFalse(range.copy(to = "unknown").available(task, access))
            assertFalse(range.copy(to = "base").available(task, access))
            assertTrue(runCatching { client.range(task, access, range.copy(to = "middle")) }.exceptionOrNull() is CodeFailure)
        }

    @Test fun bindsRecipeToTargetAndRequiresLocalGuestEvidence() =
        runTest {
            val report = """{"width":360,"content":390,"missingAlt":1,"title":"Guest","viewport":"phone","url":"file:///work/page"}"""
            val client =
                CodeClient { path, body ->
                    assertEquals("code/sessions/a/terminal", path)
                    payload = requireNotNull(body)
                    CodeReply(200, Json.encodeToString(GuestResult(task, report, 0)))
                }
            assertTrue(runCatching { client.extension(task, access, extension.copy(command = "edit")) }.isFailure)
            assertTrue(runCatching { client.extension(task, access, extension.copy(revision = "old")) }.isFailure)
            assertTrue(task.extensions(access.copy(extensions = listOf(extension.copy(targetId = "other")))).isEmpty())
            assertTrue(payload.isEmpty())
            assertEquals(390, client.extension(task, access, extension).evidence?.content)
            assertTrue(payload.contains(""""extensionId":"phone"""") && payload.contains(""""extensionRevision":"approved""""))
            assertNull(GuestResult(task, report.replace("file:///work/", "https://example.org/"), 0).evidence)
            assertNull(GuestResult(task, "plain text", 0).evidence)
        }

    @Test fun pinsResolutionToBlobAndSourceTipAndRejectsMarkers() =
        runTest {
            val preview = MergePreview("a b", "blob", "source-tip", "base", "current", "incoming", "<<<<<<< Current\n", 1)
            assertTrue(preview.resolved("Heading\n=======\n"))
            val client =
                CodeClient { path, body ->
                    if (body == null) {
                        assertEquals("code/sessions/a/file?path=a%20b&merge=target", path)
                        CodeReply(200, Json.encodeToString(preview))
                    } else {
                        payload = body
                        CodeReply(200, Json.encodeToString(task.copy(version = 5)))
                    }
                }
            val file = client.merge(task, access, "a b")
            assertTrue(runCatching { client.resolve(task, access, file, file.merged) }.isFailure)
            assertTrue(runCatching { client.resolve(task, access.copy(mergePreview = false), file, file.theirs) }.isFailure)
            assertTrue(payload.isEmpty())
            client.resolve(task, access, file, "reviewed")
            assertTrue(payload.contains(""""mergeRevision":"source-tip"""") && payload.contains(""""revision":"blob""""))
        }

    @Test fun missingAndFailedPrerequisitesBlockRunButPreserveHistory() {
        val item = CodeRoutine("check", "Check", "t", "checks", "", "r", requiresPassing = "other")
        assertTrue(item.target(access) != null)
        assertTrue(runCatching { CodeCommand.RunRoutine(item, access) }.isFailure)
        assertFalse(item.copy(prerequisiteMet = false).ready)
        assertTrue(item.copy(prerequisiteMet = true).ready)
        assertTrue(item.copy(requiresPassing = null).ready)
    }
}
