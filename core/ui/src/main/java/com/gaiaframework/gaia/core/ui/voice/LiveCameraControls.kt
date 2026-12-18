package com.gaiaframework.gaia.core.ui.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import com.gaiaframework.gaia.core.ui.R

@Composable
fun LiveModelHint(model: VoiceModel?) {
    if (model?.isLive != true) return
    val hint =
        when {
            !model.textContext -> stringResource(R.string.gaia_live_duplex_hint)
            model.continuousVideo -> stringResource(R.string.gaia_live_input_hint)
            else -> return
        }
    val camera = if (model.continuousVideo) stringResource(R.string.gaia_live_camera_hint) else ""
    Text(
        listOf(hint, camera).filter { it.isNotBlank() }.joinToString(" "),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Screen-local and intentionally never saveable. A new session, connection or view requires consent. */
internal class LiveCameraShare(
    val connection: Long,
) {
    var choosing by mutableStateOf(false)
    var sharing by mutableStateOf(false)
    var front by mutableStateOf(false)
    var preview by mutableStateOf<Bitmap?>(null)
    var error by mutableStateOf<Int?>(null)

    fun stop() {
        sharing = false
        preview = null
    }
}

@Composable
internal fun rememberCallCamera(session: VoiceSessionState): LiveCameraShare? {
    val video = session.videoConnection.takeIf { session.live && session.connection == VoiceConnectionState.ACTIVE }
    return remember(video) { video?.let(::LiveCameraShare) }
}

@Composable
internal fun rememberCallScroll(camera: LiveCameraShare?): ScrollState {
    val scroll = rememberScrollState()
    LaunchedEffect(camera?.sharing, camera?.error) {
        if (camera?.sharing == true || camera?.error != null) scroll.scrollTo(0)
    }
    return scroll
}

@Composable
internal fun LiveCameraButton(camera: LiveCameraShare) {
    var pending by remember(camera) { mutableStateOf(false) }
    val context = LocalContext.current
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (pending) {
                pending = false
                if (granted) camera.sharing = true else camera.error = R.string.gaia_live_camera_denied
            }
        }

    FilledTonalIconToggleButton(
        checked = camera.sharing,
        enabled = !pending,
        onCheckedChange = { if (it) camera.choosing = true else camera.stop() },
    ) {
        if (camera.sharing) {
            Icon(Icons.Outlined.Videocam, stringResource(R.string.gaia_live_camera_stop))
        } else {
            Icon(Icons.Outlined.VideocamOff, stringResource(R.string.gaia_live_camera_start))
        }
    }

    if (camera.choosing) {
        CameraConsent(camera, dismiss = { camera.choosing = false }) {
            camera.choosing = false
            camera.error = null
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                camera.sharing = true
            } else {
                pending = true
                permission.launch(Manifest.permission.CAMERA)
            }
        }
    }
}

@Composable
private fun CameraConsent(
    camera: LiveCameraShare,
    dismiss: () -> Unit,
    start: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.gaia_live_camera_consent)) },
        text = {
            GaiaDialogContent {
                Text(stringResource(R.string.gaia_live_camera_privacy))
                Column(Modifier.selectableGroup()) {
                    for (front in listOf(false, true)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(camera.front == front, role = Role.RadioButton) { camera.front = front },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(camera.front == front, onClick = null)
                            Text(
                                stringResource(if (front) R.string.gaia_live_camera_front else R.string.gaia_live_camera_back),
                                Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = start) { Text(stringResource(R.string.gaia_live_camera_start)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.gaia_live_camera_cancel)) } },
    )
}

@Composable
internal fun LiveCameraPreview(
    camera: LiveCameraShare,
    onControl: (VoiceControlAction) -> Unit,
) {
    camera.error?.let { CameraIssue(it) }
    if (!camera.sharing) return
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val offer by rememberUpdatedState(onControl)

    LifecycleResumeEffect(camera) {
        val capture =
            LiveCameraCapture(context, owner, onFrame = { bitmap, jpeg ->
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    camera.stop()
                    camera.error = R.string.gaia_live_camera_denied
                } else if (camera.sharing) {
                    camera.preview = bitmap
                    offer(VoiceControlAction.VideoFrame(camera.connection, jpeg))
                }
            }, onFailure = {
                camera.stop()
                camera.error = R.string.gaia_live_camera_failed
            })

        capture.start(camera.front, view.display?.rotation ?: Surface.ROTATION_0)
        onPauseOrDispose {
            capture.close()
            camera.stop()
        }
    }

    CameraViewfinder(camera)
}

@Composable
private fun CameraViewfinder(camera: LiveCameraShare) {
    val preview = camera.preview
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (preview == null) {
            val starting = stringResource(R.string.gaia_live_camera_preparing)
            CircularProgressIndicator(Modifier.semantics { contentDescription = starting })
            return@Column
        }
        Image(
            preview.asImageBitmap(),
            stringResource(R.string.gaia_live_camera_preview),
            Modifier.heightIn(max = 168.dp).clip(MaterialTheme.shapes.medium),
        )
        TextButton(
            onClick = {
                // Stop the old feed before asking for consent to show a different scene.
                camera.stop()
                camera.front = !camera.front
                camera.choosing = true
            },
        ) {
            Icon(Icons.Outlined.Cameraswitch, null)
            Text(
                stringResource(if (camera.front) R.string.gaia_live_switch_back else R.string.gaia_live_switch_front),
                Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
private fun CameraIssue(message: Int) {
    Text(stringResource(message), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
    if (message == R.string.gaia_live_camera_denied) {
        val context = LocalContext.current
        val settings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        if (settings.resolveActivity(context.packageManager) != null) {
            TextButton(onClick = { context.startActivity(settings) }) {
                Text(stringResource(R.string.gaia_live_camera_settings))
            }
        }
    }
}
