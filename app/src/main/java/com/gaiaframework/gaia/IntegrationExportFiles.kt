package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.model.IntegrationExportPolicy
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import java.util.logging.Logger

/** File timestamps keep the serving deadline independent of any process-local timer. */
internal class IntegrationExportFiles(
    private val cache: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun requireReadable(segments: List<String>) {
        val provider = segments.firstOrNull()?.takeIf { it in ROOTS } ?: return
        if (segments.size != 4 || segments[1] != "native-media") unavailable()
        val root = File(cache, "$provider/native-media")
        val directory = File(root, segments[2])
        val file = File(directory, segments[3])
        if (!ownedDirectory(root, directory) || file.canonicalFile.parentFile != directory.canonicalFile) unavailable()
        if (!file.isFile || expired(file)) {
            if (file.isFile) file.removeExpired()
            directory.removeExpired()
            unavailable()
        }
    }

    fun cleanExpired() {
        ROOTS.forEach { provider ->
            val root = File(cache, "$provider/native-media")
            root.listFiles()?.filter { ownedDirectory(root, it) }?.forEach { directory ->
                directory
                    .listFiles()
                    ?.filter { it.isFile && it.canonicalFile.parentFile == directory.canonicalFile }
                    ?.filter(::expired)
                    ?.forEach { it.removeExpired() }
                if (directory.list()?.isEmpty() == true) directory.removeExpired()
            }
        }
    }

    private fun File.removeExpired() {
        if (!delete() && exists()) {
            // Never expose a file name or URI. The provider still rejects access on every read.
            Logger.getLogger("IntegrationExportFiles").warning("Expired export cleanup will be retried on the next sweep.")
        }
    }

    private fun expired(file: File): Boolean {
        val age = now() - file.lastModified()
        return age < 0 || age >= IntegrationExportPolicy.LIFETIME_MS
    }

    private fun ownedDirectory(
        root: File,
        directory: File,
    ): Boolean =
        directory.isDirectory &&
            directory.canonicalFile.parentFile == root.canonicalFile &&
            runCatching { UUID.fromString(directory.name) }.isSuccess

    private fun unavailable(): Nothing = throw FileNotFoundException("Integration export is unavailable or expired.")

    private companion object {
        val ROOTS = setOf("google_exports", "microsoft_exports")
    }
}
