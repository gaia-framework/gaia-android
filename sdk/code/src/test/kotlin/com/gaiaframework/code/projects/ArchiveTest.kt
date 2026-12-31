package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveTest {
    private val task = """{"id":"abc","title":"Task","repository":"repo","branch":"main","host":"demo",
        "model":"sample","state":"review","version":1,"updatedAt":"now"}"""

    @Test
    fun traversesEncodedCursorAndKeepsFreshestOverlappingItem() =
        runTest {
            val api =
                CodeClient { path, _ ->
                    when (path) {
                        "code/sessions" -> CodeReply(200, """{"sessions":[$task],"next":"a+b/= ?&x"}""")
                        "code/sessions?cursor=a%2Bb%2F%3D%20%3F%26x" ->
                            CodeReply(
                                200,
                                """{"sessions":[${task.replace(":1,", ":2,")},${task.replace("abc", "def")},$task]}""",
                            )
                        else -> error("Unexpected cursor")
                    }
                }
            assertEquals(listOf("abc" to 2L, "def" to 1L), api.sessions().map { it.id to it.version })
        }

    @Test
    fun repeatedCursorAbortsWithoutServingPartialResults() =
        runTest {
            var count = 0
            val api =
                CodeClient { _, _ ->
                    check(++count <= 2)
                    CodeReply(200, """{"sessions":[],"next":"a"}""")
                }
            assertTrue(runCatching { api.sessions() }.exceptionOrNull() is CodeFailure)
        }

    @Test
    fun archiveIsVersionBoundAndCannotHideRunningWork() =
        runTest {
            val client =
                CodeClient { path, body ->
                    when (path) {
                        "code/sessions/abc" -> CodeReply(200, task)
                        "code/projects" -> {
                            val expected = """{"version":3,"action":"archive","sessionId":"abc","sessionVersion":1,"archived":true}"""
                            assertEquals(expected, body)
                            CodeReply(
                                200,
                                """{"version":4,"projects":[],
                                "items":[{"sessionId":"abc","pinned":false,"archivedVersion":1}]}""",
                            )
                        }
                        else -> error("Unexpected path")
                    }
                }
            val session = client.detail("abc")
            val result = client.changeProjects(3, ProjectChange.Archive(session, true))
            assertTrue(result.archived(session))
            assertFalse(result.archived(session.copy(version = 2)))
            assertFalse(result.archived(session.copy(state = "running")))
            assertTrue(ProjectChange.Archive(session, false).payload(4).contains(""""archived":false"""))
            assertTrue(runCatching { ProjectChange.Archive(session.copy(state = "queued"), true) }.isFailure)
        }
}
