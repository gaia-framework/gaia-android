package com.gaiaframework.gaia.core.ui

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.model.MediaExport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class NativeFileExportPresentation(
    private val isCurrent: (Long) -> Boolean,
    private val notice: (String) -> Unit,
) {
    private val requests = PrivateFileSaveRequests()
    private var saveJob: Job? = null
    var savingOwner by mutableStateOf<Long?>(null)
        private set

    fun prepare(
        owner: Long,
        export: MediaExport,
    ) {
        requests.prepare(owner, export)
    }

    fun cancel() {
        requests.clear()
        saveJob?.cancel()
        savingOwner = null
    }

    fun documentResult(
        context: Context,
        resultCode: Int,
        destination: Uri?,
        owner: Long?,
        scope: CoroutineScope,
    ) {
        val request = requests.take(owner)
        if (resultCode == Activity.RESULT_OK && destination != null) {
            if (request == null) {
                if (owner != null) notice("The file is no longer available. Download it again to save.")
            } else {
                save(context, request, destination, scope)
            }
        } else if (request != null && isCurrent(request.owner)) {
            notice("File save cancelled.")
        }
    }

    private fun save(
        context: Context,
        request: PrivateFileSaveRequest,
        destination: Uri,
        scope: CoroutineScope,
    ) {
        if (!isCurrent(request.owner)) return

        val revision = requests.startCopy()
        savingOwner = request.owner
        saveJob =
            scope.launch {
                try {
                    write(context, request, destination, revision)
                    if (isCurrent(request.owner) && requests.isCurrentCopy(revision)) notice("File saved.")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (isCurrent(request.owner) && requests.isCurrentCopy(revision)) {
                        notice("The file could not be saved. Download it again and retry.")
                    }
                } finally {
                    if (requests.isCurrentCopy(revision)) savingOwner = null
                }
            }
    }

    private suspend fun write(
        context: Context,
        request: PrivateFileSaveRequest,
        destination: Uri,
        revision: Long,
    ) = withContext(Dispatchers.IO) {
        ensureActive()
        val active = { isCurrent(request.owner) && requests.isCurrentCopy(revision) && coroutineContext[Job]?.isActive == true }
        check(active())

        checkNotNull(context.contentResolver.openInputStream(Uri.parse(request.export.contentUri))).use { input ->
            check(active())
            checkNotNull(context.contentResolver.openOutputStream(destination, "w")).use { output ->
                copyPrivateFile(input, output, INTEGRATION_SAVE_MAX_BYTES, active)
            }
        }
    }
}

private const val INTEGRATION_SAVE_MAX_BYTES = 10L * 1024 * 1024
