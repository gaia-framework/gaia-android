package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.IntegrationExportPolicy
import java.io.File
import java.util.UUID
import java.util.logging.Logger

/** Owns only explicit, temporary exports; never user-saved files or image previews. */
internal class PrivateMediaExports(
    private val root: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var generation = 0L

    @Synchronized fun session(): Long = generation

    @Synchronized fun prepare(
        session: Long,
        name: String,
    ): File {
        check(session == generation) { "Media export was cancelled." }
        check(name == File(name).name && name.isNotBlank())
        clean(false)
        val directory = File(root, "native-media/${UUID.randomUUID()}")
        check(directory.mkdirs()) { "Could not prepare media export." }
        return File(directory, name)
    }

    @Synchronized fun complete(
        session: Long,
        file: File,
    ) {
        check(session == generation && file.isFile) { "Media export was cancelled." }
    }

    @Synchronized fun remove(file: File) {
        val parent = file.parentFile ?: return
        if (parent.parentFile?.canonicalFile != File(root, "native-media").canonicalFile || !isOwned(parent)) return
        file.removeTemporaryCopy()
        parent.removeTemporaryCopy()
    }

    @Synchronized fun clean(all: Boolean) {
        if (all) generation++
        File(root, "native-media").listFiles()?.filter(::isOwned)?.forEach { directory ->
            if (all || now() - directory.lastModified() >= LIFETIME_MS) {
                directory.listFiles()?.filter(File::isFile)?.forEach { it.removeTemporaryCopy() }
                directory.removeTemporaryCopy()
            }
        }
        // Migrate only files named by the older Library exporter, not other cache owners.
        root
            .listFiles()
            ?.filter { it.isFile && it.name.matches(Regex("gaia-[A-Za-z0-9_-]+\\.[a-z0-9]+")) }
            ?.filter { all || now() - it.lastModified() >= LIFETIME_MS }
            ?.forEach { it.removeTemporaryCopy() }
    }

    private fun isOwned(file: File): Boolean = file.isDirectory && runCatching { UUID.fromString(file.name) }.isSuccess

    companion object {
        const val LIFETIME_MS = IntegrationExportPolicy.LIFETIME_MS
    }
}

/** Failed cleanup must not mask a cancellation or an earlier persistence failure. */
internal fun File.removeTemporaryCopy() {
    if (!delete() && exists()) {
        Logger.getLogger("PrivateMedia").warning("A temporary media file or directory could not be removed.")
    }
}
