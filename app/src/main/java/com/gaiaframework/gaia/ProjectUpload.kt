package com.gaiaframework.gaia

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.gaiaframework.gaia.core.model.MAX_PROJECT_DOCUMENT_BYTES
import com.gaiaframework.gaia.feature.projects.ProjectsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

@Composable
internal fun projectFileSaver(model: ProjectsViewModel): (String, ByteArray) -> Unit {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val launcher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream"),
        ) { uri ->
            val bytes = model.pendingExport
            model.pendingExport = null
            if (uri != null) {
                if (bytes == null) {
                    model.setError("The download expired. Choose Save original again.")
                } else {
                    model.enqueueOperation {
                        withContext(Dispatchers.IO) {
                            requireNotNull(resolver.openOutputStream(uri)).use { it.write(bytes) }
                        }
                    }
                }
            }
        }
    return { name, bytes ->
        model.pendingExport = bytes
        try {
            launcher.launch(name)
        } catch (_: android.content.ActivityNotFoundException) {
            model.pendingExport = null
            model.setError("No app is available to save the document.")
        }
    }
}

@Composable
internal fun projectFilePicker(model: ProjectsViewModel): (String) -> Unit {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val project = model.pendingUploadProject
            model.pendingUploadProject = null
            if (uri != null) {
                if (project == null) {
                    model.setError("The upload expired. Choose the document again.")
                } else {
                    model.uploadFile(project) { withContext(Dispatchers.IO) { readProjectFile(resolver, uri) } }
                }
            }
        }
    return { project ->
        model.pendingUploadProject = project
        launcher.launch(arrayOf("application/pdf", "text/*"))
    }
}

private fun readProjectFile(
    resolver: android.content.ContentResolver,
    uri: android.net.Uri,
): Pair<String, ByteArray> {
    val name =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: throw java.io.IOException("Cannot read the document name.")
    val bytes =
        requireNotNull(resolver.openInputStream(uri)).use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                require(output.size() + count <= MAX_PROJECT_DOCUMENT_BYTES) {
                    "Choose a document under 20 MiB."
                }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    return name to bytes
}
