package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubActionsTest {
    private val host = CodeTarget("target", "Calendar", "main", "Managed Docker", interactive = true)
    private val access =
        CodeCapabilities(
            enabled = true,
            version = 1,
            canReview = true,
            interactive = true,
            actions = setOf("push", "draft", "ready", "merge"),
            targets = listOf(host),
            customBranches = true,
        )
    private val review = CodeReview("revision", "+change", checks = listOf(CodeCheck("unit", "passed")))
    private val committed =
        CodeSession(
            "id",
            "Task",
            host.name,
            "feature/calendar",
            host.host,
            "model",
            "review",
            7,
            "today",
            targetId = host.id,
            review = review,
            commitSha = "b".repeat(40),
            commitRevision = review.revision,
            destination = "owner/calendar",
            github = true,
            githubActions = setOf("push"),
        )
    private val pushed = committed.copy(pushed = committed.commitSha, githubActions = setOf("draft"))
    private val draft = pushed.copy(pullRequest = "https://github.com/owner/calendar/pull/1", githubActions = setOf("ready"))
    private val ready = draft.copy(pullRequestReady = true, githubActions = setOf("merge"))

    @Test
    fun eachHostRequiresPermissionForTheExactStepAndRevision() {
        for (local in listOf(false, true)) {
            val permissions = access.copy(targets = listOf(host.copy(local = local)))
            val stages =
                mapOf(
                    CodeAction.PUSH to committed,
                    CodeAction.DRAFT to pushed,
                    CodeAction.READY to draft,
                    CodeAction.MERGE to ready,
                )
            for ((step, task) in stages) {
                assertEquals(listOf(step), CodeAction.entries.filter { it.available(task, permissions) })
                assertFalse(step.available(task.copy(githubActions = null), permissions))
                assertFalse(step.available(task.copy(githubActions = emptySet()), permissions))
                assertFalse(step.available(task.copy(commitRevision = "stale"), permissions))
                assertFalse(step.available(task.copy(review = review.copy(checks = emptyList())), permissions))
                assertFalse(step.available(task.copy(branch = host.branch), permissions))
                assertFalse(step.available(task.copy(destination = null), permissions))
                assertFalse(step.available(task.copy(mergedSha = "merged"), permissions))
                assertFalse(step.available(task, permissions.copy(actions = permissions.actions - step.wireName)))
            }
        }
    }

    @Test
    fun mergeRequiresReadyPullRequestCurrentPushAndTypedBranch() =
        runTest {
            assertFalse(CodeAction.MERGE.available(ready.copy(pushed = "stale"), access))
            assertFalse(CodeAction.MERGE.available(ready.copy(pullRequestReady = false), access))
            assertFalse(CodeAction.MERGE.available(ready.copy(pullRequest = null), access))
            for (input in listOf(null, "main", "feature/Calendar", "feature/calendar ")) {
                assertTrue(runCatching { CodeDecision(ready, CodeAction.MERGE, access, input) }.isFailure)
            }
            val api =
                CodeClient { route, body ->
                    assertEquals("code/sessions/id/actions", route)
                    val fields = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    assertEquals("merge", fields.getValue("action").jsonPrimitive.content)
                    assertEquals(ready.branch, fields.getValue("body").jsonPrimitive.content)
                    assertEquals("7", fields.getValue("version").jsonPrimitive.content)
                    assertEquals(review.revision, fields.getValue("revision").jsonPrimitive.content)
                    assertTrue(
                        fields
                            .getValue("requestId")
                            .jsonPrimitive.content
                            .isNotBlank(),
                    )
                    CodeReply(200, Json.encodeToString(ready.copy(version = 8, mergedSha = "receipt", githubActions = emptySet())))
                }
            val result = api.submit(CodeCommand.Review(CodeDecision(ready, CodeAction.MERGE, access, ready.branch)))
            assertEquals("receipt", result.mergedSha)
            assertEquals(emptySet<String>(), result.githubActions)
        }

    @Test
    fun optionalTaskBranchIsBoundToTheCreatedTask() =
        runTest {
            for (name in listOf("", "HEAD", "refs/test", "feature/.a", "a..b", "a//b", "a.lock", "x".repeat(129), "b".repeat(40))) {
                assertFalse(validTaskBranch(name))
            }
            assertFalse(validTaskBranch("main", "main"))
            assertFalse(validTaskBranch("feature/COM1.log"))
            assertTrue(validTaskBranch("gaia/QA-1"))
            for (name in listOf(null, committed.branch)) {
                val api =
                    CodeClient { _, body ->
                        val fields = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                        assertEquals(name != null, "branchName" in fields)
                        assertEquals(name, fields["branchName"]?.jsonPrimitive?.content)
                        CodeReply(200, Json.encodeToString(committed))
                    }
                api.submit(CodeCommand.Start(host.id, "Fix calendar", branchName = name))
            }
            val changed = CodeClient { _, _ -> CodeReply(200, Json.encodeToString(committed)) }
            val failure = runCatching { changed.submit(CodeCommand.Start(host.id, "Fix calendar", branchName = "feature/other")) }
            assertTrue((failure.exceptionOrNull() as? CodeFailure)?.conflict == true)
        }

    @Test
    fun voiceKeepsTheLocalBaseAlongsideTheNewBranch() =
        runTest {
            val api =
                CodeSpeech { _, body ->
                    val task =
                        Json
                            .parseToJsonElement(requireNotNull(body))
                            .jsonObject
                            .getValue("newTask")
                            .jsonObject
                    assertEquals("base", task.getValue("expectedBase").jsonPrimitive.content)
                    assertEquals(committed.branch, task.getValue("branchName").jsonPrimitive.content)
                    CodeReply(200, """{"id":"call"}""")
                }
            val voice = VoiceTask(host.id, "model", expectedBase = "base", branchName = committed.branch)
            assertEquals("call", api.start(null, SpeechChoice("provider", "speaker", "voice"), voice))
        }
}
