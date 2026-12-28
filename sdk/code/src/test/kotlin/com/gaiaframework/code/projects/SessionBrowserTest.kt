package com.gaiaframework.code

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionBrowserTest {
    private val task = CodeSession("id", "Ticket", "Weather", "Forecast", "Server", "Luna", "review", 1, "now")

    @Test fun everySearchFieldMatchesIndependentlyWithoutACatalog() {
        val other = CodeSession("other", "News", "Article", "main", "Cloud", "Sample", "running", 1, "now")
        val sessions = listOf(other, task)
        for (query in listOf("Ticket", "Weather", "Forecast", "Server", "Luna", "review")) {
            val result = SessionBrowser(" ${query.uppercase()} ").groups(sessions, null, false)
            assertEquals(listOf(SessionGroup("Recent", listOf(task))), result)
        }
        assertTrue(SessionBrowser("missing").groups(sessions, null, false).isEmpty())
        assertEquals(sessions, SessionBrowser().groups(sessions, null, false).single().sessions)
    }

    @Test fun largeProjectSearchKeepsPinnedAndArchivedSessionsSeparateAndInOrder() {
        val sessions = List(10_000) { task.copy(id = it.toString(), state = if (it % 17 == 0) "stopping" else "review") }
        val items =
            sessions.mapIndexed { i, session ->
                Membership(session.id, i % 7 == 0, if (i % 2 == 0) "even" else "odd", if (i % 5 == 0) 1L else null)
            }
        val catalog = CodeProjects(1, listOf(CodeProject("even", "Even", true), CodeProject("odd", "Odd", false)), items)
        val filter = SessionBrowser(query = "luna", projectId = "even")
        for (archived in listOf(false, true)) {
            val result = filter.copy(archived = archived).groups(sessions, catalog, true)
            val expected =
                sessions.filterIndexed { i, _ ->
                    i % 2 == 0 && (i % 5 == 0 && i % 17 != 0) == archived
                }
            val (pins, rest) = expected.partition { it.id.toInt() % 7 == 0 }
            assertEquals(listOf(SessionGroup("Pinned", pins), SessionGroup("Even", rest, pinnedProject = true)), result)
        }
    }
}
