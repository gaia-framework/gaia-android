package com.gaiaframework.gaia.core.ui

import com.gaiaframework.gaia.core.model.MediaExport
import kotlinx.coroutines.CancellationException
import java.io.InputStream
import java.io.OutputStream

internal data class PrivateFileSaveRequest(
    val owner: Long,
    val export: MediaExport,
)

/** Deliberately memory-only: a late document result cannot replay an export after process death. */
internal class PrivateFileSaveRequests {
    private var pending: PrivateFileSaveRequest? = null

    @Volatile private var copyRevision = 0L

    fun prepare(
        owner: Long,
        export: MediaExport,
    ) {
        pending = PrivateFileSaveRequest(owner, export)
    }

    fun take(owner: Long?): PrivateFileSaveRequest? {
        val request = pending
        pending = null
        return request?.takeIf { it.owner == owner }
    }

    fun startCopy(): Long = ++copyRevision

    fun isCurrentCopy(revision: Long): Boolean = copyRevision == revision

    fun clear() {
        pending = null
        copyRevision++
    }
}

internal fun copyPrivateFile(
    input: InputStream,
    output: OutputStream,
    maxBytes: Long,
    isCurrent: () -> Boolean,
): Long {
    val buffer = ByteArray(32 * 1024)
    var total = 0L
    while (true) {
        requireCurrentSave(isCurrent)
        val count = input.read(buffer)
        requireCurrentSave(isCurrent)
        if (count < 0) return total
        check(total + count <= maxBytes) { "File exceeds the save limit." }
        output.write(buffer, 0, count)
        total += count
    }
}

private fun requireCurrentSave(isCurrent: () -> Boolean) {
    if (!isCurrent()) throw CancellationException("File save cancelled.")
}
