package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkflowTest {
    private val first = CodeRoutine("a", "A", "one", "checks", "", "v1")
    private val second = first.copy(id = "b", prompt = "Private", requiresPassing = "a")
    private val access =
        CodeCapabilities(
            enabled = true,
            version = 1,
            targets = listOf(CodeTarget("one", "Lab", "main", "Host")),
            routines = true,
            workflows = true,
        )
    private val selection = listOf(RoutineStep(first), RoutineStep(second))
    private val current =
        """{"workflow":{"id":"flow","state":"running","steps":[
        {"id":"a","revision":"v1","after":[],"state":"running","taskId":"demo"},
        {"id":"b","revision":"v1","after":["a"],"state":"waiting"}]}}"""

    @Test
    fun bindsDependenciesAndReusesOnlyTheApprovedRequest() =
        runTest {
            val start = WorkflowChange.Start(selection, access)
            val requests = mutableListOf<String>()
            val client =
                CodeClient { route, body ->
                    assertEquals("code/workflow", route)
                    if (body != null) requests.add(body)
                    CodeReply(200, if (body?.contains("cancel") == true) current.replaceFirst("running", "cancelled") else current)
                }
            val plan = requireNotNull(client.workflow(access, start))
            assertEquals(plan, client.workflow(access, start))
            assertEquals(plan, client.workflow(access))
            assertEquals(requests.first(), requests.last())
            assertEquals(listOf("a"), plan.steps.last().after)
            assertFalse(requests.first().contains("Private"))
            val cancelled = requireNotNull(client.workflow(access, WorkflowChange.Cancel(plan)))
            assertEquals("cancelled", cancelled.state)
            assertEquals("""{"cancel":"flow"}""", requests.last())
            assertThrows(IllegalArgumentException::class.java) { WorkflowChange.Cancel(cancelled) }
        }

    @Test
    fun rejectsMissingPrerequisiteDuplicatesAndHiddenTargets() {
        listOf(
            selection.take(1),
            selection.reversed(),
            selection + selection,
            listOf(RoutineStep(first, setOf("b")), RoutineStep(second)),
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { WorkflowChange.Start(invalid, access) }
        }
        assertThrows(IllegalArgumentException::class.java) { WorkflowChange.Start(selection, access.copy(targets = emptyList())) }
        assertThrows(IllegalArgumentException::class.java) { WorkflowChange.Start(selection, access.copy(workflows = false)) }
    }
}
