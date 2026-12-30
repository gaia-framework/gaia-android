package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeReviewTest {
    private val permissions = CodeCapabilities(true, 1, canReview = true, actions = setOf("rerun", "comment", "commit", "push"))
    private val session =
        CodeSession(
            "demo",
            "Task",
            "Calendar",
            "develop",
            "Docker",
            "test",
            "review",
            7,
            "today",
            review =
                CodeReview(
                    "r2",
                    "+edited",
                    checks = listOf(CodeCheck("Calendar", "passed")),
                    files = listOf(CodeFile("calendar.js", "M")),
                ),
            destination = "internal/topic",
            commitSha = "demo-sha",
        )

    @Test
    fun localTargetsKeepReviewAndCommitButCannotPublishEvenWithStaleDestination() {
        val local = CodeTarget("disk", "Calendar", "develop", "Local Agent · Laptop", local = true)
        val caps = permissions.copy(targets = listOf(local))
        val task = session.copy(targetId = local.id)
        assertFalse(CodeAction.PUSH.available(task, caps))
        assertTrue(CodeAction.COMMIT.available(task, caps))
        assertTrue(CodeAction.RERUN.available(task, caps))
        assertTrue(CodeAction.COMMENT.available(task, caps))
        assertTrue(CodeAction.PUSH.available(task, caps.copy(targets = listOf(local.copy(local = false)))))
    }

    @Test
    fun recoveredTasksNeedCurrentPassedChecksBeforePublishing() {
        for (checks in listOf(emptyList(), listOf(CodeCheck("test", "failed")), listOf(CodeCheck("test", "running")))) {
            val task = session.copy(review = requireNotNull(session.review).copy(checks = checks))
            assertFalse(CodeAction.COMMIT.available(task, permissions))
            assertFalse(CodeAction.PUSH.available(task, permissions))
            assertTrue(CodeAction.RERUN.available(task, permissions))
        }
    }

    @Test
    fun publicationRequiresCurrentCommitAndSeparateAssistantApproval() =
        runTest {
            val target = CodeTarget("host", "Calendar", "develop", "Runner")
            val access = permissions.copy(targets = listOf(target), actions = permissions.actions + "draft")
            val task = session.copy(github = true, targetId = "host", commitRevision = "r2")
            val pushed = task.copy(pushed = task.commitSha)
            assertFalse(CodeAction.COMMIT.available(task, access))
            assertTrue(CodeAction.PUSH.available(task, access))
            assertFalse(CodeAction.PUSH.available(task.copy(commitRevision = "older"), access))
            assertFalse(CodeAction.PUSH.available(task, access.copy(interactive = true)))
            assertFalse(CodeAction.PUSH.available(pushed, access))
            assertFalse(CodeAction.DRAFT.available(task, access))
            assertFalse(CodeAction.DRAFT.available(pushed.copy(pullRequest = "https://example.test/1"), access))
            assertFalse(CodeAction.DRAFT.available(pushed.copy(github = false), access))
            assertFalse(CodeAction.DRAFT.available(pushed.copy(commitRevision = "other"), access))
            assertFalse(CodeAction.DRAFT.available(pushed, access.copy(interactive = true)))
            assertFalse(CodeAction.DRAFT.available(pushed, access.copy(targets = emptyList())))
            for (invalid in listOf("", "a\nb", "a\rb", "x".repeat(201))) {
                assertTrue(runCatching { CodeDecision(pushed, CodeAction.DRAFT, access, invalid) }.isFailure)
            }
            val api =
                CodeClient { route, body ->
                    assertEquals("code/sessions/demo/actions", route)
                    val fields = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    assertEquals("draft", fields.getValue("action").jsonPrimitive.content)
                    assertEquals("Fix calendar", fields.getValue("body").jsonPrimitive.content)
                    assertEquals("7", fields.getValue("version").jsonPrimitive.content)
                    assertEquals("r2", fields.getValue("revision").jsonPrimitive.content)
                    CodeReply(200, Json.encodeToString(pushed.copy(version = 8, pullRequest = "https://example.test/2")))
                }
            val result = api.submit(CodeCommand.Review(CodeDecision(pushed, CodeAction.DRAFT, access, "Fix calendar")))
            assertEquals("https://example.test/2", result.pullRequest)
        }

    @Test
    fun everyActionRequiresAllowedReviewOnKnownVersion() {
        for (action in CodeAction.entries.filter { it.wireName in permissions.actions }) {
            assertTrue(action.available(session, permissions))
            assertFalse(action.available(session.copy(state = "running"), permissions))
            assertFalse(action.available(session.copy(review = null), permissions))
            assertFalse(action.available(session, permissions.copy(actions = setOf("future"))))
            assertFalse(action.available(session, permissions.copy(version = 2)))
            assertFalse(action.available(session, permissions.copy(canReview = false)))
        }
        assertFalse(CodeAction.PUSH.available(session.copy(destination = null), permissions))
        assertFalse(CodeAction.PUSH.available(session.copy(commitSha = null), permissions))
        assertFalse(CodeAction.COMMIT.available(session.copy(review = CodeReview("r3", "+partial", true)), permissions))
    }

    @Test
    fun lineCommentsMustUseChangedPathsAndPositiveLineNumbers() {
        fun comment(
            path: String?,
            line: Int?,
        ) = CodeDecision(session, CodeAction.COMMENT, permissions, "Check", path, line)
        assertTrue(runCatching { comment("calendar.js", 2) }.isSuccess)
        assertTrue(runCatching { comment("other.js", 2) }.isFailure)
        assertTrue(runCatching { comment(null, 1) }.isFailure)
        assertTrue(runCatching { comment("calendar.js", 0) }.isFailure)
    }

    @Test
    fun actionsBindSnapshotAndHaveSeparateReceiptIds() =
        runTest {
            val ids = mutableSetOf<String>()
            for (action in CodeAction.entries.filter { it.wireName in permissions.actions }) {
                val api =
                    CodeClient { path, body ->
                        assertEquals("code/sessions/demo/actions", path)
                        val fields = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                        assertEquals("7", fields.getValue("version").jsonPrimitive.content)
                        assertEquals("r2", fields.getValue("revision").jsonPrimitive.content)
                        assertEquals(action.wireName, fields.getValue("action").jsonPrimitive.content)
                        assertTrue(ids.add(fields.getValue("requestId").jsonPrimitive.content))
                        assertFalse("destination" in fields || "commitSha" in fields)
                        CodeReply(200, Json.encodeToString(session.copy(version = 8)))
                    }
                val text =
                    when (action) {
                        CodeAction.COMMENT, CodeAction.COMMIT -> "Check"
                        else -> null
                    }
                val result = api.submit(CodeCommand.Review(CodeDecision(session, action, permissions, text)))
                assertEquals(8L, result.version)
            }
        }

    @Test
    fun pairingOnlySendsAnEmptyObjectAndNeverFormatsTheCode() =
        runTest {
            val api =
                CodeClient { path, body ->
                    assertEquals("code/pairings", path)
                    assertEquals("{}", body)
                    CodeReply(200, """{"code":"synthetic","expiresAt":"2030-01-01T00:00:00Z"}""")
                }
            val pair = api.pairing()
            assertEquals("synthetic", pair.code)
            assertFalse(pair.toString().contains("synthetic"))
        }
}
