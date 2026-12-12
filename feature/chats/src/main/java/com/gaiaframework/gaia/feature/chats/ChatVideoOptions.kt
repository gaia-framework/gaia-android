package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.VideoUnderstandingCapabilities
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaDialogContent

@Composable
internal fun ChatModelOptions(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    GaiaChoicePicker(
        "Model",
        state.selectedModel,
        state.imageCatalog.chatModels.map { GaiaChoice(it.id, it.name, it.id) },
        enabled = !state.uploadingMedia,
    ) { onAction(ChatsAction.SelectModel(it)) }
    FastModeSwitch(state, onAction)
    val options = state.videoCapabilities ?: return
    ExecutionPicker(options, state.chosenVideoExecution, !state.isSending) {
        onAction(ChatsAction.ConfigureVideo(it))
    }
}

@Composable
internal fun DraftVideoOptions(
    state: ChatsUiState,
    live: Boolean,
    onAction: (ChatsAction) -> Unit,
) {
    if (live || state.draftVideoCount == 0) return
    ResetVideoReview(state, onAction)
    val options = state.videoCapabilities ?: return
    val singleReview = state.draftVideoCount == 1 && options.reviewModes.any { it == "full" || it == "range" }
    if (options.allowedExecutionModes.size > 1 || singleReview) {
        VideoOptionsButton(state, options, singleReview, onAction)
    } else if (options.defaultExecutionMode == "server") {
        Text(hostedHint(options.hostedFileExpirySeconds), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ResetVideoReview(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    if (state.reviewIssue != null) {
        TextButton(onClick = { onAction(ChatsAction.ConfigureVideo(state.chosenVideoExecution, MediaReviewDraft())) }) {
            Text(stringResource(R.string.gaia_video_reset_review))
        }
    }
}

@Composable
private fun VideoOptionsButton(
    state: ChatsUiState,
    options: VideoUnderstandingCapabilities,
    singleReview: Boolean,
    onAction: (ChatsAction) -> Unit,
) {
    var open by remember(state.selectedModel, state.selectedConversationId) { mutableStateOf(false) }
    val execution = state.chosenVideoExecution ?: options.defaultExecutionMode
    val summary = if (singleReview) " · " + reviewSummary(state.videoReview) else ""
    TextButton(onClick = { open = true }, enabled = !state.isSending) {
        Text(stringResource(R.string.gaia_video_options) + " · " + executionLabel(execution) + summary)
    }
    if (!open) return
    var selected by remember { mutableStateOf(execution) }
    var review by remember { mutableStateOf(state.videoReview) }
    val issue = if (review.mode == "range") review.rangeIssue() else null
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.gaia_video_options)) },
        text = {
            GaiaDialogContent {
                ExecutionPicker(options, selected, !state.isSending) { selected = it }
                if (singleReview) ReviewPicker(options, review, issue) { review = it }
            }
        },
        confirmButton = {
            Button(
                enabled = issue == null && !state.isSending,
                onClick = {
                    onAction(ChatsAction.ConfigureVideo(selected, review))
                    open = false
                },
            ) { Text(stringResource(R.string.gaia_video_apply)) }
        },
        dismissButton = {
            TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
private fun ExecutionPicker(
    options: VideoUnderstandingCapabilities,
    selected: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    val current = selected ?: options.defaultExecutionMode
    if (options.allowedExecutionModes.size > 1) {
        val choices =
            options.allowedExecutionModes.map { id ->
                val label = executionLabel(id)
                val title = if (id == options.defaultExecutionMode) stringResource(R.string.gaia_video_default, label) else label
                GaiaChoice(id, title)
            }
        GaiaChoicePicker(stringResource(R.string.gaia_video_execution), current, choices, enabled, onSelect)
        Text(stringResource(R.string.gaia_video_session), style = MaterialTheme.typography.bodySmall)
    }
    val hint = if (current == "client") stringResource(R.string.gaia_video_client_hint) else hostedHint(options.hostedFileExpirySeconds)
    Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun executionLabel(mode: String): String =
    stringResource(if (mode == "server") R.string.gaia_video_hosted else R.string.gaia_video_client)

@Composable
private fun hostedHint(seconds: Long?): String {
    val hint = stringResource(R.string.gaia_video_hosted_hint)
    if (seconds == null) return hint
    val duration =
        when {
            seconds % 3600L == 0L -> "${seconds / 3600} h"
            seconds % 60L == 0L -> "${seconds / 60} min"
            else -> "$seconds s"
        }
    return hint + " " + stringResource(R.string.gaia_video_hosted_expiry, duration)
}

@Composable
private fun reviewSummary(review: MediaReviewDraft): String =
    if (review.mode == "range") {
        stringResource(R.string.gaia_media_time_range, review.start, review.end)
    } else {
        reviewLabel(review.mode)
    }

@Composable
private fun reviewLabel(mode: String): String =
    stringResource(
        when (mode) {
            "range" -> R.string.gaia_video_range
            "full" -> R.string.gaia_video_full
            else -> R.string.gaia_video_auto
        },
    )

@Composable
private fun ReviewPicker(
    options: VideoUnderstandingCapabilities,
    review: MediaReviewDraft,
    issue: String?,
    onChange: (MediaReviewDraft) -> Unit,
) {
    val choices = (listOf("auto") + options.reviewModes).distinct().map { GaiaChoice(it, reviewLabel(it)) }
    GaiaChoicePicker(stringResource(R.string.gaia_video_review), review.mode, choices) { onChange(review.copy(mode = it)) }
    val hint =
        when (review.mode) {
            "range" -> R.string.gaia_video_range_hint
            "full" -> R.string.gaia_video_full_hint
            else -> R.string.gaia_video_auto_hint
        }
    Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
    if (review.mode == "range") ReviewRangeFields(review, issue, onChange)
}

@Composable
internal fun ReviewRangeFields(
    review: MediaReviewDraft,
    issue: String?,
    onChange: (MediaReviewDraft) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 240.dp * LocalDensity.current.fontScale
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            maxItemsInEachRow = if (stacked) 1 else 2,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SecondsField(review.start, R.string.gaia_video_start, Modifier.weight(1f)) { onChange(review.copy(start = it)) }
            SecondsField(review.end, R.string.gaia_video_end, Modifier.weight(1f)) { onChange(review.copy(end = it)) }
        }
    }
    if (issue != null && review.start.isNotBlank() && review.end.isNotBlank()) {
        Text(
            issue,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun SecondsField(
    value: String,
    @androidx.annotation.StringRes label: Int,
    modifier: Modifier,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        singleLine = true,
        label = { Text(stringResource(label)) },
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = if (label == R.string.gaia_video_start) ImeAction.Next else ImeAction.Done,
            ),
    )
}
