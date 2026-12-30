package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RelatedTasksTest {
    private val parent = CodeSession("parent", "Web", "Web", "web", "Lab", "one", "review", 4, "now")
    private val child = RelatedTask("api", "two", "API", "Studio", "api", 2, "review", false)

    private suspend fun read(children: List<RelatedTask>): CodeSession {
        val task = parent.copy(relatedTasks = children)
        val api =
            CodeClient { path, body ->
                check(path == "code/sessions/parent" && body == null)
                CodeReply(200, Json.encodeToString(CodeSession.serializer(), task))
            }
        return api.detail(parent.id)
    }

    @Test
    fun onlyDistinctBoundedChildrenCanBeNavigationTargets() =
        runTest {
            assertEquals(emptyList<RelatedTask>(), read(emptyList()).relatedTasks)
            assertEquals(child, read(listOf(child)).relatedTasks.single())
            listOf(
                listOf(child.copy(id = parent.id)),
                listOf(child.copy(id = "../other")),
                listOf(child, child),
                listOf(child.copy(targetId = "")),
                listOf(child.copy(version = 0)),
                List(17) { child.copy(id = "child-$it") },
            ).forEach { invalid ->
                val failure = runCatching { read(invalid) }.exceptionOrNull()
                assertTrue(failure is IllegalArgumentException)
            }
        }
}
