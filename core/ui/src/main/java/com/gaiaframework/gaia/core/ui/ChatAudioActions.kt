package com.gaiaframework.gaia.core.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun rememberChatAudioRecorder(
    maxDurationSeconds: Int?,
    onAttach: (PickedAudio) -> Unit,
    onError: (String) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var capture by remember { mutableStateOf<ChatAudioRecording?>(null) }
    var pending by remember { mutableStateOf(false) }
    val discard = {
        capture?.close()
        capture = null
    }
    LifecycleStartEffect(Unit) { onStopOrDispose { discard() } }
    val finish = {
        capture?.let { active ->
            capture = null
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    deliverAudio(onAttach, onError) { active.finish().let { it.copy(durationUs = audioDurationUs(it.bytes)) } }
                } finally {
                    active.close()
                }
            }
        }
        Unit
    }
    val start = {
        if (capture == null) {
            try {
                capture =
                    ChatAudioRecording.start(context, maxDurationSeconds, finish) {
                        discard()
                        onError("Recording stopped. Try recording again.")
                    }
            } catch (_: Exception) {
                onError("Could not start recording. Check microphone access and try again.")
            }
        }
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (pending) {
                pending = false
                if (granted) start() else onError("Microphone access is needed to record. You can still attach an audio file.")
            }
        }
    capture?.let { RecordingDialog(it, finish, discard) }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            start()
        } else {
            pending = true
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

private suspend fun deliverAudio(
    onAttach: (PickedAudio) -> Unit,
    onError: (String) -> Unit,
    read: suspend () -> PickedAudio,
) {
    val audio =
        try {
            withContext(Dispatchers.IO) { read() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: AudioSelectionException) {
            onError(error.message.orEmpty())
            return
        } catch (_: Exception) {
            onError("Could not read this audio clip. Choose a file or record again.")
            return
        }
    onAttach(audio)
}

@Composable
private fun RecordingDialog(
    capture: ChatAudioRecording,
    finish: () -> Unit,
    discard: () -> Unit,
) {
    var seconds by remember(capture) { mutableLongStateOf(0) }
    LaunchedEffect(capture) {
        while (true) {
            seconds = (SystemClock.elapsedRealtime() - capture.startedAt) / 1000
            if (seconds >= capture.limitMs / 1000) {
                finish()
                break
            }
            delay(250)
        }
    }
    AlertDialog(
        onDismissRequest = discard,
        title = { Text(stringResource(R.string.gaia_ui_recording_title)) },
        text = { Text(stringResource(R.string.gaia_ui_recording_timer, seconds / 60, seconds % 60, capture.limitMs / 1000)) },
        confirmButton = { Button(onClick = finish, enabled = seconds > 0) { Text(stringResource(R.string.gaia_ui_attach_recording)) } },
        dismissButton = { TextButton(onClick = discard) { Text(stringResource(R.string.gaia_ui_discard_recording)) } },
    )
}
