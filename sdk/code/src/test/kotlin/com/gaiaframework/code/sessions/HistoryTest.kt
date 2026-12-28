package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private val legacy =
        """
        {"id":"demo","title":"Task","repository":"repo","branch":"main","host":"Managed",
        "model":"m","state":"review","version":2,"updatedAt":"now","history":[{"prompt":"Ready"}]}
        """.trimIndent()

    @Test fun olderServersStillUseInlineTurns() =
        runTest {
            val task = CodeClient { _, _ -> CodeReply(200, legacy) }.detail("demo")
            assertEquals(0, task.historyStart)
            assertEquals(1, task.turnCount)
        }

    @Test fun seeksToAbsoluteTurnWithoutWalkingTheConversation() =
        runTest {
            val client =
                CodeClient { path, body ->
                    assertEquals("code/sessions/a%20b/history?start=99960", path)
                    assertEquals(null, body)
                    val page = (99960..99999).joinToString { """{"prompt":"$it"}""" }
                    CodeReply(200, """{"historyStart":99960,"historyTotal":100000,"history":[$page]}""")
                }
            val page = client.history("a b", 99960)
            assertEquals("99999", page.history.last().prompt)
            assertEquals(40, page.history.size)
        }

    @Test fun rejectsAnUnexpectedPositionOrShortPage() =
        runTest {
            val client =
                CodeClient { _, _ ->
                    CodeReply(200, """{"historyStart":0,"historyTotal":40,"history":[{"prompt":"example"}]}""")
                }
            assertTrue(runCatching { client.history("demo", 1) }.exceptionOrNull() is CodeFailure)
            assertTrue(runCatching { client.history("demo", 0) }.exceptionOrNull() is CodeFailure)
            assertTrue(runCatching { client.history("demo", -1) }.exceptionOrNull() is IllegalArgumentException)
        }

    @Test fun readsTowardNewerCallsWithoutAccumulatingPages() =
        runTest {
            val client =
                CodeSpeech { path, _ ->
                    assertEquals("code/voice/history?sessionId=id&limit=80&after=anchor", path)
                    CodeReply(200, """{"messages":[{"id":"one","speaker":"assistant","text":"Ready"}],"before":"one"}""")
                }
            assertEquals(
                "one",
                client
                    .historyPage("id", after = "anchor")
                    .messages
                    .single()
                    .id,
            )
            assertTrue(runCatching { client.historyPage("id", "one", "two") }.exceptionOrNull() is IllegalArgumentException)
        }

    @Test fun savedCallCursorIsOpaqueAndCannotRepeat() =
        runTest {
            val client =
                CodeSpeech { path, _ ->
                    assertEquals("code/voice/history?sessionId=abc%20d&limit=80&before=a%2Fb%3F", path)
                    CodeReply(200, """{"messages":[],"before":"a/b?"}""")
                }
            assertTrue(runCatching { client.historyPage("abc d", "a/b?") }.exceptionOrNull() is IllegalArgumentException)
        }
}
