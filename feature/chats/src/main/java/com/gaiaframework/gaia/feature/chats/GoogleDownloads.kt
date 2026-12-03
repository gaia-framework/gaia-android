package com.gaiaframework.gaia.feature.chats

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.GoogleIntegrationRepository
import com.gaiaframework.gaia.core.domain.features.MicrosoftIntegrationRepository
import com.gaiaframework.gaia.core.model.GoogleDownloadLink
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.MicrosoftDownloadLink
import com.gaiaframework.gaia.core.ui.NativeFileExportDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

val LocalGoogleDownload = staticCompositionLocalOf<(String) -> Unit> { {} }

data class GoogleDownloadState(
    val busy: Boolean = false,
    val export: MediaExport? = null,
    val error: String? = null,
)

@HiltViewModel
class GoogleDownloadsViewModel
    @Inject
    constructor(
        private val repository: GoogleIntegrationRepository,
        private val microsoftRepository: MicrosoftIntegrationRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(GoogleDownloadState())
        val state = mutableState.asStateFlow()
        private var sessionId: Long? = null
        private var sessionInitialized = false
        private var downloadJob: Job? = null
        private var cleanup: Job? = null
        private var revision = 0L

        fun session(id: Long?) {
            if (sessionInitialized && sessionId == id) return
            sessionInitialized = true
            sessionId = id
            revision++
            downloadJob?.cancel()
            mutableState.value = GoogleDownloadState()
            val previous = cleanup
            cleanup =
                viewModelScope.launch {
                    previous?.join()
                    repository.clearDownloads()
                    microsoftRepository.clearDownloads()
                }
        }

        fun download(path: String) {
            val target = downloadTarget(path) ?: return
            val (microsoft, id) = target
            val owner = sessionId ?: return
            if (mutableState.value.busy) return
            val request = ++revision
            mutableState.value = GoogleDownloadState(busy = true)
            downloadJob =
                viewModelScope.launch {
                    try {
                        cleanup?.join()
                        val export = if (microsoft) microsoftRepository.download(id) else repository.download(id)
                        if (isCurrent(owner, request)) mutableState.value = GoogleDownloadState(export = export)
                    } catch (_: CancellationException) {
                        // Cancellation and session changes already clear their own presentation.
                    } catch (_: Exception) {
                        if (isCurrent(owner, request)) {
                            mutableState.value =
                                GoogleDownloadState(
                                    error =
                                        "This integration download is unavailable, expired, or larger than 10 MiB. " +
                                            "Request the file again and retry.",
                                )
                        }
                    }
                }
        }

        fun cancel() {
            revision++
            downloadJob?.cancel()
            mutableState.value = GoogleDownloadState(error = "Integration download cancelled.")
        }

        fun handled() {
            mutableState.value = GoogleDownloadState()
        }

        fun exportNotice(message: String) {
            mutableState.value = GoogleDownloadState(error = message)
        }

        fun ownsSession(id: Long?): Boolean = id != null && sessionId == id

        private fun isCurrent(
            owner: Long,
            request: Long,
        ): Boolean = sessionId == owner && revision == request

        internal fun takeExport(id: Long?): MediaExport? {
            if (id == null || sessionId != id) return null
            val export = mutableState.value.export ?: return null
            mutableState.value = GoogleDownloadState()
            return export
        }
    }

@Composable
fun GoogleDownloadSessionScope(
    sessionId: Long?,
    content: @Composable () -> Unit,
) {
    val viewModel = hiltViewModel<GoogleDownloadsViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(sessionId) { viewModel.session(sessionId) }
    NativeFileExportDialog(
        state.export.takeIf { viewModel.ownsSession(sessionId) },
        sessionId,
        viewModel::takeExport,
        viewModel::ownsSession,
        viewModel::exportNotice,
    )
    CompositionLocalProvider(LocalGoogleDownload provides viewModel::download, content = content)
    GoogleDownloadNotice(state, viewModel)
}

@Composable
private fun GoogleDownloadNotice(
    state: GoogleDownloadState,
    viewModel: GoogleDownloadsViewModel,
) {
    if (state.busy || state.error != null) {
        AlertDialog(
            onDismissRequest = { if (state.busy) viewModel.cancel() else viewModel.handled() },
            title = { Text(if (state.busy) "Downloading file…" else "Integration download") },
            text = { Text(state.error ?: "Preparing a private file to save or share.") },
            confirmButton = {
                TextButton(onClick = { if (state.busy) viewModel.cancel() else viewModel.handled() }) {
                    Text(if (state.busy) "Cancel download" else "OK")
                }
            },
        )
    }
}

private fun downloadTarget(path: String): Pair<Boolean, String>? {
    MicrosoftDownloadLink.id(path)?.let { return true to it }
    return GoogleDownloadLink.id(path)?.let { false to it }
}
