package com.gaiaframework.gaia.feature.chats

import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.domain.features.IntegrationFile
import com.gaiaframework.gaia.core.domain.features.IntegrationFiles
import com.gaiaframework.gaia.core.model.IntegrationDownload
import com.gaiaframework.gaia.core.model.IntegrationFileAction
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.integrationFileActions
import com.gaiaframework.gaia.core.ui.DeskReviews
import com.gaiaframework.gaia.core.ui.LocalMarkdownAppLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

val LocalIntegrationFiles = staticCompositionLocalOf<IntegrationFiles?> { null }

@Composable
fun ChatIntegrationFiles(
    items: List<RunContent>,
    openLink: (String) -> Unit,
    content: @Composable ((String) -> Unit) -> Unit,
) {
    DeskReviews(items)
    val repository = LocalIntegrationFiles.current
    val actions = remember(items, repository) { repository?.let { integrationFileActions(items, it.endpoint) }.orEmpty() }
    if (repository == null || actions.isEmpty()) {
        content(openLink)
        return
    }

    val state = remember(repository) { FileSaveState(repository) }
    val download = rememberDownloadAction(state, actions)
    val appLink: (String) -> Boolean = { target ->
        val ref = IntegrationDownload.parse(target, repository.endpoint)
        if (ref != null) download(ref)
        ref != null
    }
    CompositionLocalProvider(LocalMarkdownAppLink provides appLink) {
        content { target -> if (!appLink(target)) openLink(target) }
    }
    DownloadButtons(actions, state.busy, download)
    if (state.failed) Text(stringResource(R.string.download_file_failed), color = MaterialTheme.colorScheme.error)
}

@Composable
private fun DownloadButtons(
    actions: List<IntegrationFileAction>,
    busy: Boolean,
    download: (IntegrationDownload) -> Unit,
) {
    actions.forEach { action ->
        val provider = if (action.file.provider == "google") R.string.download_google_file else R.string.download_microsoft_file
        TextButton(onClick = { download(action.file) }, enabled = !busy) {
            Icon(Icons.Outlined.Download, contentDescription = null)
            Text(action.name?.let { stringResource(R.string.download_file_named, it) } ?: stringResource(provider))
        }
    }
}

@Composable
private fun rememberDownloadAction(
    state: FileSaveState,
    actions: List<IntegrationFileAction>,
): (IntegrationDownload) -> Unit {
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    // Restore the picker across rotation without saving its URL, file name or bytes.
    var pickerKey by rememberSaveable { mutableStateOf<String?>(null) }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val selected = actions.firstOrNull { it.file.pickerKey() == pickerKey }?.file
            pickerKey = null
            val uri = result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK }
            scope.launch { state.finish(selected, resolver, uri) }
        }
    return { ref ->
        if (pickerKey == null && !state.busy) {
            scope.launch {
                state.prepare(ref) { file ->
                    pickerKey = ref.pickerKey()
                    save.launch(
                        Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(file.mime)
                            .putExtra(Intent.EXTRA_TITLE, file.name),
                    )
                }
                if (state.failed) pickerKey = null
            }
        }
    }
}

private fun IntegrationDownload.pickerKey(): String =
    MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).joinToString("") { "%02x".format(it) }

private class FileSaveState(
    private val files: IntegrationFiles,
) {
    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var pending: IntegrationFile? = null

    suspend fun prepare(
        ref: IntegrationDownload,
        openPicker: (IntegrationFile) -> Unit,
    ) {
        busy = true
        failed = false
        handleFailure {
            val file = files.fetch(ref)
            pending = file
            openPicker(file)
        }
    }

    suspend fun finish(
        ref: IntegrationDownload?,
        resolver: ContentResolver,
        uri: Uri?,
    ) {
        try {
            if (uri == null) return
            handleFailure {
                checkNotNull(ref)
                val file = pending ?: files.fetch(ref)
                withContext(Dispatchers.IO) { checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(file.bytes) } }
            }
        } finally {
            pending = null
            busy = false
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun handleFailure(action: suspend () -> Unit) {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            pending = null
            failed = true
            busy = false
        }
    }
}
