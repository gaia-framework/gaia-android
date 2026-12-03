package com.gaiaframework.gaia

import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.model.IntegrationExportPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

class IntegrationFileProviderTest {
    @Test
    fun integrationExportsAreReadableButUnrelatedCacheIsNotShared() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val authority = "${context.packageName}.files"
        val directories =
            listOf("google_exports", "microsoft_exports", "unrelated_private_cache")
                .map { File(context.cacheDir, "$it/native-media/${UUID.randomUUID()}") }
        try {
            directories.forEachIndexed { index, directory ->
                check(directory.mkdirs())
                val file = File(directory, "provider.txt").apply { writeText("synthetic export $index") }
                if (index < 2) {
                    val uri = FileProvider.getUriForFile(context, authority, file)
                    val actual =
                        context.contentResolver
                            .openInputStream(uri)!!
                            .bufferedReader()
                            .use { it.readText() }
                    assertEquals("synthetic export $index", actual)
                    check(file.setLastModified(System.currentTimeMillis() - IntegrationExportPolicy.LIFETIME_MS))
                    assertThrows(FileNotFoundException::class.java) { context.contentResolver.openInputStream(uri) }
                } else {
                    assertThrows(IllegalArgumentException::class.java) {
                        FileProvider.getUriForFile(context, authority, file)
                    }
                }
            }
        } finally {
            directories.forEach { directory ->
                directory.listFiles()?.forEach(File::delete)
                directory.delete()
            }
        }
    }
}
