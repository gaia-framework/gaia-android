package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentQuestionTest {
    private val capabilities = CodeCapabilities(enabled = true, version = 1, renameSessions = true, questions = true)
    private val summary = """"id":"a b","repository":"demo","branch":"main","host":"managed","model":"sample","updatedAt":"now""""
    private val task = """{$summary,"state":"running","title":"Title","version":4}"""
    private val current = Json.decodeFromString<CodeSession>(task).copy(question = AgentQuestion("q1", "Which color?"))

    @Test
    fun readsQuestionsAndCompactionWhileOlderResponsesStayCompatible() =
        runTest {
            val extra =
                """"question":{"id":"q1","text":"Which color?","options":["Blue","Green"]},
                    "compaction":{"state":"compacting","at":"2026-10-09T12:30:00Z"}"""
            val api =
                CodeClient { path, _ ->
                    when (path) {
                        "code/sessions" -> CodeReply(200, """{"sessions":[{${task.drop(1).dropLast(1)},$extra}]}""")
                        "code/sessions/a%20b" -> CodeReply(200, task)
                        "code/capabilities" -> CodeReply(200, """{"version":1,"enabled":true}""")
                        else -> error("Unexpected path")
                    }
                }
            val row = api.sessions().single()
            assertEquals(listOf("Blue", "Green"), row.question?.options)
            assertEquals("compacting", row.compaction?.state)
            assertNull(api.detail(row.id).question)
            assertFalse(api.capabilities().questions)
            assertFalse(api.capabilities().renameSessions)
        }

    @Test
    fun scopesAnswersByQuestionAndPreservesTheOriginalRenamePrecondition() =
        runTest {
            val writes = mutableListOf<String>()
            val api =
                CodeClient { path, body ->
                    writes.add(path + " " + requireNotNull(body))
                    CodeReply(200, """{$summary,"state":"running","title":"New title","version":5}""")
                }
            api.answer(current, capabilities, "q1", QuestionResponse.Reply("  My choice  "))
            api.answer(current, capabilities, "q1", QuestionResponse.Skip)
            api.rename(current, capabilities, " New title ")
            assertEquals(
                listOf(
                    """code/sessions/a%20b/answer {"questionId":"q1","answer":"My choice"}""",
                    """code/sessions/a%20b/answer {"questionId":"q1","skip":true}""",
                    """code/sessions/a%20b/rename {"title":"New title","previousTitle":"Title"}""",
                ),
                writes,
            )
        }

    @Test
    fun rejectsWithdrawnCapabilitiesAndChangedQuestionsWithoutWriting() =
        runTest {
            val api = CodeClient { _, _ -> error("Unexpected request") }
            val skip = QuestionResponse.Skip
            assertTrue(runCatching { api.answer(current, capabilities, "q2", skip) }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching { api.answer(current, CodeCapabilities(), "q1", skip) }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching { api.rename(current, CodeCapabilities(), "Title") }.exceptionOrNull() is IllegalArgumentException)
            assertThrows(IllegalArgumentException::class.java) { QuestionResponse.Reply(" ") }
            assertThrows(IllegalArgumentException::class.java) { QuestionResponse.Reply("x".repeat(4001)) }
            assertTrue(validSessionTitle("x".repeat(120)))
            assertFalse(validSessionTitle("x".repeat(121)))
            assertFalse(validSessionTitle("unsafe\ntitle"))
            assertFalse(validSessionTitle("   "))
        }

    @Test
    fun acceptsAnswerAndSkipHistoryWithoutTreatingAnEchoAsDelivery() =
        runTest {
            val history =
                """"history":[{"prompt":"Styles","clarifications":[{"question":"Color?","answer":"Blue"},{"question":"Size?"}]}]"""
            val api =
                CodeClient { _, body ->
                    val extra = if (body == null) history else """"question":{"id":"q1","text":"Which color?"}"""
                    CodeReply(200, """{$summary,"state":"running","title":"Title","version":5,$extra}""")
                }
            val turns = api.detail(current.id).history
            assertEquals(listOf("Blue", null), turns.single().clarifications.map { it.answer })
            val repeated = runCatching { api.answer(current, capabilities, "q1", QuestionResponse.Skip) }
            assertEquals(409, (repeated.exceptionOrNull() as CodeFailure).status)
        }

    @Test
    fun rejectsOlderResponses() =
        runTest {
            val api = CodeClient { _, _ -> CodeReply(200, task) }
            val error = runCatching { api.answer(current.copy(version = 6), capabilities, "q1", QuestionResponse.Skip) }
            assertEquals(409, (error.exceptionOrNull() as CodeFailure).status)
        }
}
