package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckBatchTest {
    private val first = CodeSession("a", "Private", "Repo", "main", "Host", "Model", "review", 2, "", review = CodeReview("tip", "text"))
    private val second = first.copy(id = "b")
    private val group = listOf(first, second)

    @Test
    fun storesOnlyPreconditionsAndReusesIssuedIds() =
        runTest {
            val receipts =
                group.map {
                    """{"sessionId":"${it.id}","revision":"tip","version":2,"requestId":"original-${it.id}"}"""
                }
            val catalog = """{"version":5,"projects":[],"items":[],"checkBatch":$receipts}"""
            val api =
                CodeClient { path, body ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, """{"enabled":true,"version":1,"checkBatches":true}""")
                        "code/projects" -> {
                            if (body != null) {
                                val expected =
                                    """{"version":4,"action":"saveCheckBatch","reviews":[
                                        {"sessionId":"a","version":2,"revision":"tip"},
                                        {"sessionId":"b","version":2,"revision":"tip"}]}"""
                                assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(body))
                            }
                            CodeReply(200, catalog)
                        }
                        else -> error("Unexpected route")
                    }
                }
            assertTrue(api.capabilities().checkBatches)
            val stored = api.changeProjects(4, ProjectChange.SaveCheckBatch(group))
            assertTrue(stored.validCheckBatch)
            assertEquals(stored.checkBatch, api.projects().checkBatch)
            assertTrue(stored.checkBatch.first().matches(first))
            assertFalse(stored.checkBatch.first().matches(first.copy(version = 3)))
            val forget = Json.parseToJsonElement(ProjectChange.ForgetCheckBatch.payload(stored.version)).jsonObject
            assertEquals("""{"version":5,"action":"forgetCheckBatch"}""", forget.toString())
        }

    @Test
    fun rejectsAmbiguousOrInvalidSelectionAndReceipts() {
        val invalid =
            listOf(
                listOf(first),
                listOf(first, first),
                List(9) { first.copy(id = "$it") },
                listOf(first, second.copy(review = null)),
                listOf(first, second.copy(queuedPrompt = "queued")),
                listOf(first, second.copy(state = "running")),
            )
        invalid.forEach { rows ->
            assertThrows(IllegalArgumentException::class.java) { ProjectChange.SaveCheckBatch(rows) }
        }
        val receipt = LinkedCheck("a", 2, "tip", "original")
        val catalog = CodeProjects(3, emptyList(), emptyList())
        assertFalse(catalog.copy(checkBatch = listOf(receipt, receipt.copy(sessionId = "b"))).validCheckBatch)
        assertFalse(catalog.copy(checkBatch = listOf(receipt, receipt.copy(requestId = "other"))).validCheckBatch)
    }
}
