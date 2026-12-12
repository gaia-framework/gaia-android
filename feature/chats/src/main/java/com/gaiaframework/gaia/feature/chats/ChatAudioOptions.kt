package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaDialogContent

@Composable
internal fun FastModeSwitch(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    if (!state.supportsFastMode) return
    val checked = state.fastModeEnabled
    Row(
        modifier =
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, !state.isSending, Role.Switch) {
                onAction(ChatsAction.FastMode(it))
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.gaia_fast_mode), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.gaia_fast_mode_hint), style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, enabled = !state.isSending, onCheckedChange = null)
    }
}

@Composable
internal fun DraftMediaOptions(
    state: ChatsUiState,
    live: Boolean,
    onAction: (ChatsAction) -> Unit,
) {
    if (!live && state.pendingUploadCount > 0 && state.mediaIssue == null) UploadStatus(state)
    DraftMediaAttachments(state.attachments, onAction, enabled = !state.isSending)
    if (live) return
    DraftVideoOptions(state, live, onAction)
    if (state.audioClips.isNotEmpty()) AudioOptions(state, onAction)
}

@Composable
private fun UploadStatus(state: ChatsUiState) {
    val progress = state.uploadProgress
    val total = progress?.totalBytes
    val message =
        when {
            !state.uploadingMedia -> stringResource(R.string.gaia_media_uploaded_on_send)
            progress?.hashing == true -> stringResource(R.string.gaia_media_preparing, state.pendingUploadCount)
            else -> stringResource(R.string.gaia_media_uploading, state.pendingUploadCount)
        }
    Text(
        message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    if (!state.uploadingMedia) return
    if (total == null || total <= 0) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(progress = { progress.processedBytes.toFloat() / total }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun AudioOptions(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    val segment = state.audioSegmentSeconds
    val clip = state.audioClips.singleOrNull()
    if (segment == null || clip == null) {
        if (state.audioReview.mode == "range") {
            TextButton(onClick = { onAction(ChatsAction.ConfigureAudio(MediaReviewDraft())) }, enabled = !state.isSending) {
                Text(stringResource(R.string.gaia_audio_clear_range))
            }
        }
        if (segment != null && state.audioClips.any { it.showSegmentHint(segment) }) AudioSegmentsHint(segment)
        return
    }
    val review = state.audioReview
    var open by remember(clip.id, state.selectedModel) { mutableStateOf(false) }
    val summary =
        if (review.mode == "range") {
            stringResource(R.string.gaia_media_time_range, review.start, review.end)
        } else {
            stringResource(R.string.gaia_audio_whole)
        }
    TextButton(onClick = { open = true }, enabled = !state.isSending) {
        Text(stringResource(R.string.gaia_audio_review) + " · " + summary)
    }
    if (clip.showSegmentHint(segment)) AudioSegmentsHint(segment)
    if (!open) return
    AudioDialog(clip, review, segment, { open = false }) {
        onAction(ChatsAction.ConfigureAudio(it))
        open = false
    }
}

private fun ChatImageAttachment.showSegmentHint(segment: Int): Boolean = audioDurationUs == null || audioDurationUs > segment * 1_000_000L

@Composable
private fun AudioSegmentsHint(segment: Int) {
    Text(
        stringResource(R.string.gaia_audio_segments, segment),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AudioDialog(
    clip: ChatImageAttachment,
    initial: MediaReviewDraft,
    segment: Int,
    dismiss: () -> Unit,
    apply: (MediaReviewDraft) -> Unit,
) {
    var review by remember { mutableStateOf(initial) }
    val range = review.mode == "range"
    val issue = if (range) review.rangeIssue(clip.audioDurationUs) else null
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.gaia_audio_review)) },
        text = {
            GaiaDialogContent {
                val choices =
                    listOf(
                        GaiaChoice("auto", stringResource(R.string.gaia_audio_whole)),
                        GaiaChoice("range", stringResource(R.string.gaia_video_range)),
                    )
                GaiaChoicePicker(stringResource(R.string.gaia_audio_section), review.mode, choices) { review = review.copy(mode = it) }
                clip.audioDurationUs?.let { Text(stringResource(R.string.gaia_audio_duration, it / 1_000_000.0)) }
                if (range) {
                    Text(stringResource(R.string.gaia_audio_range_hint), style = MaterialTheme.typography.bodySmall)
                    ReviewRangeFields(review, issue) { review = it }
                }
                if (clip.showSegmentHint(segment)) AudioSegmentsHint(segment)
            }
        },
        confirmButton = {
            Button(onClick = { apply(if (range) review else MediaReviewDraft()) }, enabled = issue == null) {
                Text(stringResource(R.string.gaia_video_apply))
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
