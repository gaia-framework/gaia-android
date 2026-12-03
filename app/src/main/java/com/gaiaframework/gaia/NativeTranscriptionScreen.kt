package com.gaiaframework.gaia

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import com.gaiaframework.gaia.feature.transcription.TranscriptionAction
import com.gaiaframework.gaia.feature.transcription.TranscriptionContent
import com.gaiaframework.gaia.feature.transcription.TranscriptionPlatformActions
import com.gaiaframework.gaia.feature.transcription.TranscriptionViewModel
import kotlinx.coroutines.launch

@Composable
internal fun NativeTranscriptionScreen(
    viewModel: TranscriptionViewModel = hiltViewModel(key = "transcription:${LocalPrivateFeatureScope.current}"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val microphone = rememberTranscriptionMicrophone(viewModel::onAction)
    val export = rememberTranscriptExporter(viewModel::onAction)
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { viewModel.onAction(TranscriptionAction.Import(it.toString())) }
        }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onAction(TranscriptionAction.Cancel) }
    DisposableEffect(viewModel) { onDispose { viewModel.onAction(TranscriptionAction.Cancel) } }
    TranscriptionContent(
        state,
        viewModel::onAction,
        TranscriptionPlatformActions(
            importAudio = { picker.launch(arrayOf("audio/*", "video/mp4", "video/webm")) },
            microphone = microphone,
            export = { export(transcriptExport(state, it)) },
        ),
    )
}

@Composable
private fun rememberTranscriptionMicrophone(onAction: (TranscriptionAction) -> Unit): (TranscriptionAction) -> Unit {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<TranscriptionAction?>(null) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = pending
            pending = null
            if (granted && action != null) {
                scope.launch { lifecycle.withResumed { onAction(action) } }
            } else {
                onAction(TranscriptionAction.PlatformError("Microphone access was not granted. You can still import an audio file."))
            }
        }
    DisposableEffect(Unit) { onDispose { pending = null } }
    return { action ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            onAction(action)
        } else {
            pending = action
            launcher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}
