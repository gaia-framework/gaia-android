package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FailureRecoveryTest {
    private val access =
        CodeCapabilities(
            enabled = true,
            version = 1,
            projects = true,
            archive = true,
            canReview = true,
            failureRecovery = true,
            actions = setOf("rerun", "commit"),
            targets = listOf(CodeTarget("repo", "Demo", "main", "host", local = true)),
        )
    private val issue = FailureEvidence("one", "verification", "incomplete", retryCheck = true, revision = "r")
    private val task =
        CodeSession(
            "demo",
            "Sample",
            "Demo",
            "topic",
            "host",
            "model",
            "failed",
            8,
            "now",
            review = CodeReview("r", "diff"),
            targetId = "repo",
            attentionReason = "failure",
            failure = issue,
        )
    private val projects = CodeProjects(56, emptyList(), listOf(Membership(task.id, true, acknowledgedFailureId = "one")))

    @Test
    fun sharedExampleRetainsIdentityAcrossSerialization() {
        val resource = requireNotNull(javaClass.getResourceAsStream("/recovery-examples.json"))
        val sample = Json.parseToJsonElement(resource.bufferedReader().use { it.readText() }).jsonObject
        val task = Json.decodeFromString<CodeSession>(sample.getValue("session").toString())
        val catalog = Json.decodeFromString<CodeProjects>(sample.getValue("organization").toString())
        val caps = Json.decodeFromString<CodeCapabilities>(sample.getValue("capabilities").toString())
        val change = requireNotNull(task.acknowledgment(caps, catalog))
        assertEquals(sample["undo"], Json.parseToJsonElement(change.payload(catalog.version)))
        assertFalse(task.needsAttention(catalog, caps))
        assertFalse(task.copy(canContinue = false).resumable)
        assertFalse(CodeAction.RERUN.available(task.copy(checkConfigured = false), access))
    }

    @Test
    fun acceptsOnlyTheCurrentFailedVerification() {
        assertTrue(CodeAction.RERUN.available(task, access))
        assertFalse(CodeAction.COMMIT.available(task, access))
        assertFalse(CodeAction.RERUN.available(task, access.copy(failureRecovery = false)))
        assertFalse(CodeAction.RERUN.available(task, access.copy(canReview = false)))
        assertFalse(CodeAction.RERUN.available(task.copy(accessMode = "read"), access))
        assertFalse(CodeAction.RERUN.available(task.copy(canContinue = false), access))
        listOf(
            null,
            issue.copy(retryCheck = false),
            issue.copy(phase = "setup"),
            issue.copy(outcome = "unknown"),
            issue.copy(outcome = "unconfigured"),
            issue.copy(revision = "old"),
        ).forEach { assertFalse(CodeAction.RERUN.available(task.copy(failure = it), access)) }
        assertEquals("Changes saved. Verification didn’t complete.", task.failureDescription())
        assertEquals("Verification didn’t complete.", task.copy(review = null).failureDescription())
        assertEquals("No check configured.", task.copy(failure = issue.copy(outcome = "unconfigured")).failureDescription())
    }

    @Test
    fun reviewQuestionOutranksAnAcknowledgedVerdict() {
        val pending =
            task.copy(
                state = "review",
                question = AgentQuestion("pending", "What should I check?"),
                failure = issue.copy(outcome = "failed", retryCheck = false),
            )
        assertEquals("question", pending.rawAttention())
        assertTrue(pending.needsAttention(projects, access))
        assertTrue(pending.copy(attentionReason = null).needsAttention(projects, access))
        assertFalse(pending.copy(question = null).needsAttention(projects, access))
        assertFalse(pending.copy(state = "stopped").needsAttention(projects, access))
        assertFalse(pending.copy(state = "stopping").needsAttention(projects, access))
    }

    @Test
    fun exactOccurrenceAndArchiveAreIndependent() {
        assertFalse(task.copy(version = 10).needsAttention(projects, access))
        assertTrue(task.copy(failure = issue.copy(id = "next")).needsAttention(projects, access))
        assertTrue(task.copy(attentionReason = "question").needsAttention(projects, access))
        assertTrue(task.copy(attentionReason = "approval").needsAttention(projects, access))
        assertTrue(task.copy(state = "blocked").needsAttention(projects, access))
        assertFalse(task.copy(state = "stopping", attentionReason = "approval").needsAttention(projects, access))
        assertFalse(task.copy(state = "stopped", attentionReason = "question").needsAttention(projects, access))
        assertNull(task.acknowledgment(access.copy(failureRecovery = false), projects))
        assertFalse(requireNotNull(task.acknowledgment(access, projects)).acknowledged)
        val archived = projects.copy(items = listOf(Membership(task.id, false, archivedVersion = task.version)))
        assertNull(task.acknowledgment(access, archived))
        assertFalse(task.needsAttention(archived, access))
        assertTrue(task.copy(version = 9).needsAttention(archived, access))
        assertFalse(archived.archived(task.copy(state = "running")))
        val fallback =
            task.copy(
                state = "review",
                failure = null,
                attentionReason = null,
                review = CodeReview("r", "", checks = listOf(CodeCheck("test", "failed"))),
            )
        assertTrue(fallback.needsAttention(null, access))
        assertTrue(CodeAction.RERUN.available(fallback, access.copy(failureRecovery = false)))
    }

    @Test
    fun checkOnlyAndAcknowledgmentBindDifferentVersions() =
        runTest {
            val sent = mutableListOf<String>()
            val api =
                CodeClient { path, body ->
                    when (path) {
                        "code/sessions/demo/actions" -> {
                            sent.add(requireNotNull(body))
                            CodeReply(200, Json.encodeToString(task.copy(version = 9)))
                        }
                        "code/projects" -> {
                            sent.add(requireNotNull(body))
                            CodeReply(200, Json.encodeToString(projects))
                        }
                        else -> error("Unexpected route")
                    }
                }
            val command = CodeCommand.Review(CodeDecision(task, CodeAction.RERUN, access))
            api.submit(command)
            val sentBody = Json.parseToJsonElement(sent.single()).jsonObject
            assertEquals(setOf("action", "version", "revision", "requestId", "failureId"), sentBody.keys)
            assertEquals("8", sentBody["version"].toString())
            assertEquals("\"one\"", sentBody["failureId"].toString())
            assertNotNull(sentBody["requestId"])
            api.changeProjects(projects.version, requireNotNull(task.acknowledgment(access, projects)))
            assertEquals(
                """{"version":56,"action":"acknowledgeFailure","sessionId":"demo","failureId":"one","acknowledged":false}""",
                sent.last(),
            )
        }

    @Test
    fun organizationUsesTheNewestVisibleTaskInFirstSeenOrder() {
        val second = task.copy(id = "second", state = "review", failure = null)
        val archived = projects.copy(items = listOf(Membership(task.id, true, archivedVersion = 8)))
        val pages = listOf(task.copy(version = 7), second, task, task.copy(version = 7))
        assertEquals(listOf(task, second), pages.newestSessions())
        assertEquals(listOf(second), SessionBrowser().groups(pages, archived, true).single().sessions)
        assertEquals(listOf(task), SessionBrowser(archived = true).groups(pages, archived, true).single().sessions)
        assertTrue(SessionBrowser().groups(pages, null, true).isEmpty())
        assertEquals(
            2,
            SessionBrowser()
                .groups(pages, null, false)
                .single()
                .sessions.size,
        )
    }
}
