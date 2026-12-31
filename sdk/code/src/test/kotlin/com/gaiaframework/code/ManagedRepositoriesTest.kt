package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagedRepositoriesTest {
    private val id = "98765432101234567890"
    private val sha = "a".repeat(40)
    private val row = """"repository":"demo/calendar","branch":"main","repositoryId":"$id","private":true"""
    private val snapshot = """{"page":2,"limit":4,"connected":true,"hasMore":true,"available":[{$row}],"imported":[]}"""

    @Test
    fun searchEncodesQueryAndImportPinsIdentity() =
        runTest {
            val client =
                CodeClient { path, body ->
                    if (body == null) {
                        assertEquals("code/github/repositories?q=demo%2Fcal%20%26%20%23&page=2", path)
                        CodeReply(200, snapshot)
                    } else {
                        assertEquals("code/github/repositories", path)
                        assertEquals("""{"action":"import","repository":"demo/calendar","repositoryId":"$id"}""", body)
                        CodeReply(200, """{"ok":true}""")
                    }
                }
            val page = client.repositories("demo/cal & #", 2)
            val change = RepositoryChange(RepositoryOperation.IMPORT, page.available.single())
            assertTrue(change.item.isPrivate && page.permits(change))
            assertFalse(page.copy(limit = 0).permits(change))
            assertFalse(page.copy(connected = false).permits(change))
            client.changeRepository(change)
            assertTrue(runCatching { client.repositories("a".repeat(101), 1) }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching { client.repositories("", 0) }.exceptionOrNull() is IllegalArgumentException)
        }

    @Test
    fun refreshAndRemoveRequireExactImportedRevision() =
        runTest {
            val installed = """{$row,"targetId":"managed","revision":"$sha","updatedAt":"2026-12-30T18:20:00Z"}"""
            val response = snapshot.replace("\"imported\":[]", "\"imported\":[$installed]")
            val writes = mutableListOf<String>()
            val client =
                CodeClient { _, body ->
                    if (body == null) {
                        CodeReply(200, response)
                    } else {
                        writes += body
                        CodeReply(200, """{"ok":true}""")
                    }
                }
            val page = client.repositories("", 2)
            assertFalse(page.permits(RepositoryChange(RepositoryOperation.IMPORT, page.available.single())))
            val row = page.imported.single()
            for (operation in listOf(RepositoryOperation.REFRESH, RepositoryOperation.REMOVE)) {
                val change = RepositoryChange(operation, row)
                assertTrue(page.permits(change))
                assertFalse(page.permits(change.copy(item = row.copy(revision = "b".repeat(40)))))
                assertEquals(operation == RepositoryOperation.REMOVE, page.copy(connected = false).permits(change))
                client.changeRepository(change)
                assertEquals("""{"action":"${operation.name.lowercase()}","targetId":"managed","revision":"$sha"}""", writes.last())
            }
            assertEquals(2, writes.size)
            assertTrue(runCatching { client.repositories("", 1) }.exceptionOrNull() is CodeFailure)
            assertTrue(runCatching { row.copy(revision = "not a SHA") }.isFailure)
        }
}
