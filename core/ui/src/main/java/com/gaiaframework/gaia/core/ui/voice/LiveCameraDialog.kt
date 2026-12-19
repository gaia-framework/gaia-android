package com.gaiaframework.gaia.core.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.DialogSystemBars
import com.gaiaframework.gaia.core.ui.R

/** Own the camera outside the scrolling transcript, even when the call is embedded in chat. */
@Composable
internal fun LiveCameraDialog(
    session: VoiceSessionState,
    camera: LiveCameraShare?,
    onControl: (VoiceControlAction) -> Unit,
    reviewAttention: (() -> Unit)?,
) {
    if (camera?.sharing != true) return

    Dialog(
        onDismissRequest = camera::stop,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        DialogSystemBars()
        Surface(Modifier.fillMaxSize().testTag("voice-camera-stage")) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                val preview: @Composable (Modifier) -> Unit = { modifier ->
                    Box(modifier.background(Color.Black)) {
                        LiveCameraPreview(camera, onControl)
                    }
                }
                if (maxWidth > maxHeight && maxWidth >= 560.dp) {
                    val rail = (maxWidth * 0.38f).coerceIn(264.dp, 356.dp)
                    Row(Modifier.fillMaxSize()) {
                        preview(Modifier.weight(1f).fillMaxHeight())
                        Column(Modifier.width(rail).fillMaxHeight()) {
                            CameraHeader(camera, session.durationSeconds)
                            CameraCaption(session, Modifier.weight(1f))
                            CameraReviewAction(camera, reviewAttention)
                            CameraActions(session, camera, onControl)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        CameraHeader(camera, session.durationSeconds)
                        preview(Modifier.weight(1f).fillMaxWidth())
                        CameraCaption(session, Modifier.fillMaxWidth())
                        CameraReviewAction(camera, reviewAttention)
                        CameraActions(session, camera, onControl)
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraHeader(
    camera: LiveCameraShare,
    duration: Long,
) {
    val status =
        when {
            !camera.previewing -> R.string.gaia_live_camera_preparing
            camera.front -> R.string.gaia_live_share_front
            else -> R.string.gaia_live_share_back
        }
    val stop = stringResource(R.string.gaia_live_camera_stop)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val compact = maxWidth < 315.dp || LocalDensity.current.fontScale > 1.15f
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    stringResource(status),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (camera.previewing) Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                    Text(
                        voiceDuration(duration),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Button(onClick = camera::stop, modifier = Modifier.semantics { contentDescription = stop }) {
                Text(stringResource(if (compact) R.string.gaia_live_camera_stop_short else R.string.gaia_live_camera_stop_label))
            }
        }
    }
}

@Composable
private fun CameraCaption(
    session: VoiceSessionState,
    modifier: Modifier,
) {
    val latest =
        remember(session.captions, session.captionPreviews, session.typedInputs) {
            voiceCaptionRows(session).lastOrNull { it.text.isNotBlank() }
        }
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        val lines = if (LocalDensity.current.fontScale > 1.3f || maxHeight < 84.dp) 1 else 2
        Column(Modifier.widthIn(max = 560.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
            if (latest != null) {
                Text(
                    stringResource(if (latest.speaker == "assistant") R.string.gaia_ui_gaia else R.string.gaia_ui_you),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            val idle = if (session.muted) R.string.gaia_live_camera_muted else R.string.gaia_live_camera_listening
            val style = MaterialTheme.typography.bodyLarge
            val height = with(LocalDensity.current) { style.lineHeight.toDp() * lines }
            // Android's start ellipsis only supports one line. Anchor the full text to the last visible line.
            Box(Modifier.height(height).clipToBounds().testTag("voice-camera-caption"), contentAlignment = Alignment.Center) {
                Text(
                    latest?.text ?: stringResource(idle),
                    modifier = Modifier.wrapContentHeight(Alignment.Bottom, unbounded = true),
                    textAlign = TextAlign.Center,
                    style = style,
                )
            }
        }
    }
}

@Composable
private fun CameraReviewAction(
    camera: LiveCameraShare,
    reviewAttention: (() -> Unit)?,
) {
    if (reviewAttention == null) return
    val notice = stringResource(R.string.gaia_live_camera_review_hint)
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        FilledTonalButton(
            onClick = {
                camera.stop()
                reviewAttention()
            },
            modifier =
                Modifier.semantics {
                    liveRegion = LiveRegionMode.Assertive
                    contentDescription = notice
                },
        ) {
            Text(stringResource(R.string.gaia_live_camera_review), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun CameraActions(
    session: VoiceSessionState,
    camera: LiveCameraShare,
    onControl: (VoiceControlAction) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        val target = Modifier.size(52.dp)
        FilledTonalIconToggleButton(session.muted, { onControl(VoiceControlAction.Microphone(it)) }, target) {
            Icon(
                if (session.muted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                stringResource(if (session.muted) R.string.gaia_live_camera_unmute else R.string.gaia_live_camera_mute),
            )
        }
        FilledTonalIconButton(
            modifier = target,
            onClick = {
                // Keep the new scene private until the caller confirms the lens change.
                camera.stop()
                camera.front = !camera.front
                camera.choosing = true
            },
        ) {
            Icon(
                Icons.Outlined.Cameraswitch,
                stringResource(if (camera.front) R.string.gaia_live_switch_back else R.string.gaia_live_switch_front),
            )
        }
        FilledTonalIconToggleButton(session.outputMuted, { onControl(VoiceControlAction.Output(it)) }, target) {
            Icon(
                if (session.outputMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                stringResource(if (session.outputMuted) R.string.gaia_live_camera_unmute_output else R.string.gaia_live_camera_mute_output),
            )
        }
        FilledIconButton(
            modifier = target,
            onClick = {
                camera.stop()
                onControl(VoiceControlAction.End)
            },
            colors =
                IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
        ) {
            Icon(Icons.Outlined.CallEnd, stringResource(R.string.gaia_ui_end_call))
        }
    }
}
