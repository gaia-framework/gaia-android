package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GithubFollowUpTest {
    private val head = "a".repeat(40)
    private val task =
        CodeSession(
            "demo",
            "Calendar",
            "Calendar",
            "feature/calendar",
            "Managed Docker",
            "one",
            "review",
            4,
            "now",
            github = true,
            review = CodeReview("revision", ""),
            commitRevision = "revision",
            commitSha = head,
            pushed = head,
            pullRequest = "https://github.com/sample/calendar/pull/1",
        )

    @Test
    fun onlyAnExplicitTurnCanSendTheReviewedPush() =
        runTest {
            val requests = mutableListOf<Pair<String, String>>()
            val client =
                CodeClient { path, body ->
                    requests += path to requireNotNull(body)
                    CodeReply(200, Json.encodeToString(CodeSession.serializer(), task))
                }
            val prompt = "Summarize the changes."
            client.submit(CodeCommand.Turn(task, prompt, githubHead = task.reviewedGithubHead))
            client.submit(CodeCommand.Turn(task, prompt))
            client.submit(CodeCommand.Queue(task.copy(state = "running", attempt = "new"), prompt))
            client.submit(CodeCommand.Start("calendar", prompt))

            assertEquals("code/sessions/demo/turns", requests.first().first)
            val payload = Json.parseToJsonElement(requests.first().second).jsonObject
            assertEquals(setOf("version", "prompt", "requestId", "githubHead"), payload.keys)
            assertEquals(head, payload.getValue("githubHead").jsonPrimitive.content)
            assertEquals(prompt, payload.getValue("prompt").jsonPrimitive.content)
            requests.drop(1).forEach { (_, body) -> assertFalse("githubHead" in Json.parseToJsonElement(body).jsonObject) }
        }

    @Test
    fun aReviewedPushCanBeInspectedBeforeOpeningAPullRequest() {
        val branch = task.copy(pullRequest = null)
        assertEquals(head, branch.reviewedGithubHead)
        assertEquals(head, CodeCommand.Turn(branch, "Check the build", githubHead = branch.reviewedGithubHead).githubHead)
        assertNull(branch.copy(pushed = null).reviewedGithubHead)
    }

    @Test
    fun refusesToBindAnUnrelatedOrStaleHead() {
        assertThrows(IllegalArgumentException::class.java) { CodeCommand.Turn(task, "Check", githubHead = "b".repeat(40)) }
        listOf(
            task.copy(github = false),
            task.copy(state = "failed"),
            task.copy(review = null),
            task.copy(commitRevision = "old"),
            task.copy(commitSha = "", pushed = ""),
            task.copy(commitSha = null),
            task.copy(pushed = "b".repeat(40)),
            task.copy(pushed = null),
            task.copy(queuedPrompt = "later"),
            task.copy(mergedSha = "b".repeat(40)),
        ).forEach { snapshot ->
            assertNull(snapshot.reviewedGithubHead)
            assertThrows(IllegalArgumentException::class.java) { CodeCommand.Turn(snapshot, "Check", githubHead = head) }
        }
    }
}
