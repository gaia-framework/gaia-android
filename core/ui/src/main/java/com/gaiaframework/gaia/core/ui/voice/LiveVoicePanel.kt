package com.gaiaframework.gaia.core.ui.voice

import android.media.AudioManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.model.ImageResultProjection
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunContentReconciliation
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.generatedMusicIds
import com.gaiaframework.gaia.core.model.generatedVideoIds
import com.gaiaframework.gaia.core.ui.ConversationSources
import com.gaiaframework.gaia.core.ui.DeskReviews
import com.gaiaframework.gaia.core.ui.GaiaMarkdown
import com.gaiaframework.gaia.core.ui.GeneratedMusicCard
import com.gaiaframework.gaia.core.ui.GeneratedVideoCard
import com.gaiaframework.gaia.core.ui.InlineProgressText
import com.gaiaframework.gaia.core.ui.MessageSourcesMenu
import com.gaiaframework.gaia.core.ui.R
import com.gaiaframework.gaia.core.ui.ReasoningDetails
import com.gaiaframework.gaia.core.ui.SavedImageCard
import com.gaiaframework.gaia.core.ui.ToolInvocationDetails
import com.gaiaframework.gaia.core.ui.companion.VoiceCompanion

/** Shared presentation only; authenticated control and media resolution stay in domain services. */
@Suppress("LongParameterList") // Call state, actions and bounded layout remain explicit.
@Composable
fun LiveVoicePanel(
    session: VoiceSessionState,
    review: VoiceReviewState,
    onControl: (VoiceControlAction) -> Unit,
    onReview: (VoiceReviewAction) -> Unit,
    modifier: Modifier = Modifier,
    scrollContent: Boolean = false,
) {
    val ended = session.connection in setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)
    val camera = rememberCallCamera(session)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GaiaCard(Modifier.fillMaxWidth().testTag("voice-call-controls")) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CallStatus(session)
                if (!ended) {
                    if (camera == null) VoiceCompanion(session, review, compact = scrollContent)
                    VoiceControls(session, onControl, camera)
                }
                VoiceActivity(session.sessionId, review, onReview) { reviewAttention ->
                    LiveCameraDialog(session, camera, onControl, reviewAttention)
                }
            }
        }

        BoxWithConstraints(if (scrollContent) Modifier.weight(1f) else Modifier) {
            val content = if (scrollContent) Modifier.verticalScroll(rememberCallScroll(camera)) else Modifier
            // Leave room for the composer and the context banner, even in a compact call panel.
            val captionLimit = if (scrollContent) (maxHeight - 160.dp).coerceIn(160.dp, 480.dp) else 220.dp
            Column(content.fillMaxWidth().testTag("voice-call-content"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (camera != null) {
                    CameraIssue(camera.error)
                    VoiceCompanion(session, review, compact = scrollContent)
                }
                LiveSessionNotices(session)
                VoiceCaptions(session, captionLimit)
                if (!ended) LiveInputControls(session, onControl)
                review.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                VoiceTaskArtifact(review, onReview)
                DeskReviews(review.tasks.flatMap { it.partialContent }, voice = true)
                VoiceRecordings(session, review, ended, onReview)
            }
        }
    }
}

@Composable
private fun LiveSessionNotices(session: VoiceSessionState) {
    session.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (session.restoredContext) {
        Text(stringResource(R.string.gaia_ui_conversation_context_restored), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun LiveInputControls(
    session: VoiceSessionState,
    onControl: (VoiceControlAction) -> Unit,
) {
    if (session.textContext) VoiceInputComposer(session, onControl)
    VoiceRecordingConsent(session, onControl)
}

@Composable
private fun CallStatus(session: VoiceSessionState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            voiceConnectionLabel(session.connection),
            Modifier.weight(1f).padding(end = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleMedium,
        )
        Text(voiceDuration(session.durationSeconds), style = MaterialTheme.typography.labelLarge)
    }
}

private fun voiceConnectionLabel(state: VoiceConnectionState): String =
    when (state) {
        VoiceConnectionState.IDLE -> "Call ended"
        VoiceConnectionState.CONNECTING -> "Connecting…"
        VoiceConnectionState.ACTIVE -> "Ready"
        VoiceConnectionState.INTERRUPTED -> "Reconnecting…"
        VoiceConnectionState.FAILED -> "Call unavailable"
    }

internal fun voiceDuration(seconds: Long): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

@Composable
private fun VoiceRecordingPlayback(
    review: VoiceReviewState,
    enabled: Boolean,
    onStop: () -> Unit,
    onEnded: (Long) -> Unit,
    onFailed: (Long) -> Unit,
) {
    val finished by rememberUpdatedState(onEnded)
    val failed by rememberUpdatedState(onFailed)
    val context = LocalContext.current
    val player = remember(context) { VoiceRecordingPlayer(context) }
    ReplayVolumeKeys(enabled && review.playbackActive)
    DisposableEffect(player) {
        onDispose {
            player.dispose()
            onStop()
        }
    }
    LaunchedEffect(review.playbackRevision, review.playbackUrl, enabled) {
        player.dispose()
        val revision = review.playbackRevision

        if (enabled) {
            review.playbackUrl?.let {
                player.toggle(it, onCompleted = { finished(revision) }, onFailed = { failed(revision) })
            }
        }
    }

    if (player.preparing) Text(stringResource(R.string.gaia_ui_preparing_recording))
    if (review.playbackActive) {
        TextButton(onClick = {
            context.getSystemService(AudioManager::class.java)?.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_SAME,
                AudioManager.FLAG_SHOW_UI,
            )
        }) { Text(stringResource(R.string.gaia_ui_replay_volume)) }
        TextButton(onClick = {
            player.dispose()
            onStop()
        }) { Text(stringResource(R.string.gaia_ui_stop_playback)) }
    }
    player.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun ReplayVolumeKeys(active: Boolean) {
    val activity = LocalActivity.current
    DisposableEffect(activity, active) {
        val previous = activity?.volumeControlStream
        val ownsVolumeKeys = active && activity != null

        if (ownsVolumeKeys) activity.volumeControlStream = AudioManager.STREAM_MUSIC
        onDispose {
            if (ownsVolumeKeys && activity.volumeControlStream == AudioManager.STREAM_MUSIC) {
                activity.volumeControlStream = checkNotNull(previous)
            }
        }
    }
}

@Composable
private fun VoiceControls(
    session: VoiceSessionState,
    onControl: (VoiceControlAction) -> Unit,
    camera: LiveCameraShare?,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledTonalIconToggleButton(
            checked = session.muted,
            onCheckedChange = { onControl(VoiceControlAction.Microphone(it)) },
        ) {
            Icon(
                if (session.muted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                contentDescription = if (session.muted) "Unmute mic" else "Mute mic",
            )
        }
        FilledTonalIconToggleButton(
            checked = session.outputMuted,
            onCheckedChange = { onControl(VoiceControlAction.Output(it)) },
        ) {
            Icon(
                if (session.outputMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = if (session.outputMuted) "Enable output" else "Mute output",
            )
        }
        if (camera != null) LiveCameraButton(camera)
        Button(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp),
            onClick = { onControl(VoiceControlAction.End) },
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
        ) {
            if (camera == null) {
                Icon(Icons.Outlined.CallEnd, null)
                Spacer(Modifier.width(8.dp))
            }
            Text(stringResource(R.string.gaia_ui_end_call))
        }
    }
    Text(
        stringResource(
            R.string.gaia_ui_session_status,
            if (session.muted) "Mic muted" else "Mic on",
            if (session.outputMuted) "GAIA audio muted" else "GAIA audio on",
        ),
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun VoiceRecordingConsent(
    session: VoiceSessionState,
    onControl: (VoiceControlAction) -> Unit,
) {
    if (!session.recordingAllowed) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.gaia_ui_record_full_call), style = MaterialTheme.typography.titleSmall)
            Text(
                if (session.recordingActive) {
                    stringResource(
                        R.string.gaia_ui_recording_is_on,
                    )
                } else {
                    stringResource(R.string.gaia_ui_off_unless_you_enable_it)
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(
            modifier = Modifier.semantics { contentDescription = "Record full call" },
            checked = session.recordingActive,
            enabled = session.connection == VoiceConnectionState.ACTIVE,
            onCheckedChange = { onControl(VoiceControlAction.Recording(it)) },
        )
    }

    if (session.recordingStatus !in setOf("off", "active")) {
        Text(stringResource(R.string.gaia_ui_recording_value, session.recordingStatus), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun VoiceCaptions(
    session: VoiceSessionState,
    limit: Dp,
) {
    val rows = remember(session.captions, session.typedInputs, session.captionPreviews) { voiceCaptionRows(session) }
    val position = rememberLazyListState()
    LaunchedEffect(rows.lastOrNull()) {
        if (rows.isEmpty() || position.isScrollInProgress) return@LaunchedEffect
        val lastVisible =
            position.layoutInfo.visibleItemsInfo
                .lastOrNull()
                ?.index ?: -1

        if (!position.canScrollForward || lastVisible >= rows.lastIndex - 1) {
            position.scrollToItem(rows.lastIndex)
            // A single reply can grow taller than the viewport, especially at large text sizes.
            val layout = position.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull() ?: return@LaunchedEffect
            val overflow = last.offset + last.size - layout.viewportEndOffset
            if (overflow > 0) position.scrollBy(overflow.toFloat())
        }
    }

    if (rows.isNotEmpty()) {
        Text(stringResource(R.string.gaia_ui_live_captions), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = limit),
            state = position,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(rows, key = { it.id }) { entry ->
                VoiceCaptionContent(entry)
            }
        }
    }
}

@Composable
private fun VoiceCaptionContent(entry: VoiceCaptionRow) {
    val assistant = entry.speaker == "assistant"
    val tint = if (assistant) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val background = if (assistant) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerHigh
    Surface(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, shape = MaterialTheme.shapes.medium, color = background) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(if (assistant) R.string.gaia_ui_gaia else R.string.gaia_ui_you),
                style = MaterialTheme.typography.labelMedium,
                color = tint,
            )
            if (entry.text.isNotBlank()) {
                Text(
                    entry.text,
                    color = if (entry.partial) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
            if (entry.imageCount > 0) Text(if (entry.imageCount == 1) "1 image attached" else "${entry.imageCount} images attached")
        }
    }
}

@Composable
private fun VoiceRecordings(
    session: VoiceSessionState,
    review: VoiceReviewState,
    ended: Boolean,
    onReview: (VoiceReviewAction) -> Unit,
) {
    if (session.recordings.isNotEmpty()) {
        Text(stringResource(R.string.gaia_ui_saved_audio), style = MaterialTheme.typography.titleMedium)
        if (!ended) Text(stringResource(R.string.gaia_ui_end_the_call_to_play_saved_audio), style = MaterialTheme.typography.bodySmall)
        VoiceRecordingCollectionActions(session, review, ended, onReview)
        Text(
            stringResource(R.string.gaia_ui_recording_playback_description),
            style = MaterialTheme.typography.bodySmall,
        )
        session.recordings.forEach { recording ->
            val label =
                if (recording.kind ==
                    "full_call"
                ) {
                    stringResource(R.string.gaia_ui_full_call)
                } else {
                    stringResource(R.string.gaia_ui_gaia_audio)
                }
            Row {
                Text(
                    stringResource(R.string.gaia_ui_recording_status, label, recording.index + 1, recording.status),
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    modifier = Modifier.semantics { contentDescription = "Play $label segment ${recording.index + 1}" },
                    enabled = ended && recording.mediaId != null,
                    onClick = { recording.mediaId?.let { onReview(VoiceReviewAction.Replay(it)) } },
                ) { Text(stringResource(R.string.gaia_ui_play)) }
            }
        }
        VoiceRecordingPlayback(
            review,
            enabled = ended,
            onStop = { onReview(VoiceReviewAction.StopReplay) },
            onEnded = { onReview(VoiceReviewAction.PlaybackEnded(it)) },
            onFailed = { onReview(VoiceReviewAction.PlaybackFailed(it)) },
        )
    }
}

@Composable
internal fun VoiceTaskContent(
    task: RunRecovery,
    onReview: (VoiceReviewAction) -> Unit,
) {
    MessageSourcesMenu(task.webSources)
    if (task.run.resultMessageId != null && task.conversationSources.isNotEmpty()) {
        ConversationSources(task.conversationSources) { onReview(VoiceReviewAction.Preview(task.run.id, it)) }
    }

    task.partialContent.forEachIndexed { index, content ->
        key(task.run.id, RunContentReconciliation.identity(content) ?: "${content.type}:$index") {
            VoiceTaskText(content)
            if (content.type == "tool_invocation" && (task.pendingApproval == null || content.status != "requires_approval")) {
                VoiceTaskTool(content)
            }

            if (content.type == "image") ImageResultProjection.reference(content)?.let { SavedImageCard(it) }
            VoiceTaskFile(content) { mediaId -> onReview(VoiceReviewAction.OpenArtifact(task.run.id, mediaId)) }
        }
    }
}

@Composable
private fun VoiceTaskText(content: RunContent) {
    content.text?.let {
        when (content.type) {
            "reasoning_text" -> ReasoningDetails(it)
            "text" -> GaiaMarkdown(it)
            "intermediate_text" ->
                if (content.contentItemId?.startsWith("subagent_update_") == true) {
                    InlineProgressText(it, style = MaterialTheme.typography.bodyLarge)
                } else {
                    GaiaMarkdown(it)
                }
            else -> Text(it)
        }
    }
}

@Composable
private fun VoiceTaskTool(content: RunContent) {
    ToolInvocationDetails(content)
    content.generatedMusicIds().forEach { mediaId -> key(mediaId) { GeneratedMusicCard(mediaId) } }
    content.generatedVideoIds().forEach { mediaId -> key(mediaId) { GeneratedVideoCard(mediaId) } }
    ImageResultProjection.images(content).forEach { image -> SavedImageCard(image) }
}

@Composable
private fun VoiceTaskFile(
    content: RunContent,
    open: (String) -> Unit,
) {
    val mediaId = content.mediaId ?: return

    if (content.type !in setOf("file", "document", "audio", "video")) return
    TextButton(onClick = { open(mediaId) }) { Text(stringResource(R.string.gaia_ui_open_value, content.fileName ?: content.type)) }
}
