package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.model.IntegrationExportPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

class IntegrationExportFilesTest {
    @get:Rule val temporary = TemporaryFolder()
    private val now = 2_000_000L

    @Test
    fun `failed directory cleanup never authorizes an expired grant or removes its sibling`() {
        val expired = export("google_exports", now - IntegrationExportPolicy.LIFETIME_MS)
        val sibling = File(expired.parentFile, "fresh").apply { writeText("keep") }
        val segments = expired.relativeTo(temporary.root).invariantSeparatorsPath.split('/')
        val exports = IntegrationExportFiles(temporary.root) { now }
        repeat(2) {
            assertThrows(FileNotFoundException::class.java) { exports.requireReadable(segments) }
        }
        assertFalse(expired.exists())
        assertTrue(sibling.isFile)
    }

    @Test
    fun `a recreated provider refuses an existing grant at the exact lifetime boundary`() {
        for (provider in listOf("google_exports", "microsoft_exports")) {
            val file = export(provider, now - IntegrationExportPolicy.LIFETIME_MS + 1)
            val segments = file.relativeTo(temporary.root).invariantSeparatorsPath.split('/')
            IntegrationExportFiles(temporary.root) { now }.requireReadable(segments)

            assertThrows(FileNotFoundException::class.java) {
                IntegrationExportFiles(temporary.root) { now + 1 }.requireReadable(segments)
            }
            assertFalse(file.exists())
        }
    }

    @Test
    fun `background cleanup removes only expired owned exports and retains fresh and unrelated files`() {
        val expired = export("google_exports", now - IntegrationExportPolicy.LIFETIME_MS)
        val fresh = export("microsoft_exports", now)
        val unrelated =
            File(temporary.root, "media_exports/fixture.txt").apply {
                parentFile.mkdirs()
                writeText("keep")
            }
        val unowned =
            File(temporary.root, "google_exports/native-media/not-owned/fixture.txt")
                .apply {
                    parentFile.mkdirs()
                    writeText("keep")
                }

        IntegrationExportFiles(temporary.root) { now }.cleanExpired()

        assertFalse(expired.exists())
        assertTrue(fresh.exists())
        assertTrue(unrelated.exists())
        assertTrue(unowned.exists())
    }

    @Test
    fun `integration routes cannot traverse outside their owned export directory`() {
        val file = export("google_exports", now)
        val segments = file.relativeTo(temporary.root).invariantSeparatorsPath.split('/')
        assertThrows(FileNotFoundException::class.java) {
            IntegrationExportFiles(temporary.root) { now }.requireReadable(segments.dropLast(1) + "../fixture.txt")
        }
        assertTrue(file.exists())
    }

    private fun export(
        provider: String,
        timestamp: Long,
    ): File =
        File(temporary.root, "$provider/native-media/${UUID.randomUUID()}/fixture.txt").apply {
            check(parentFile.mkdirs())
            writeText("synthetic file")
            check(setLastModified(timestamp))
        }
}
