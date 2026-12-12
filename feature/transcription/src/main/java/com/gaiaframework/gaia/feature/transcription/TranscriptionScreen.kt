package com.gaiaframework.gaia.feature.transcription

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaCopyButton

@Composable
fun TranscriptionContent(
    state: TranscriptionUiState,
    onAction: (TranscriptionAction) -> Unit,
    platform: TranscriptionPlatformActions,
) {
    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            Modifier.weight(1f).testTag("transcription-content"),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { GaiaHeading(stringResource(R.string.transcription_title)) }
            item {
                Text(
                    stringResource(R.string.transcription_privacy),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item { ModePicker(state, onAction) }
            if (state.loading) item { CircularProgressIndicator() }
            item {
                TextButton({ onAction(TranscriptionAction.Refresh) }, enabled = !state.busy && !state.loading) {
                    Text(stringResource(R.string.transcription_refresh))
                }
            }
            if (!state.loading && state.models.isEmpty()) item { Text(stringResource(R.string.transcription_no_models)) }
            item { TranscriptionModelPicker(state, onAction) }
            item { TranscriptionOptionsContent(state, onAction) }
            item { TranscriptionInputContent(state, onAction, platform) }
            state.error?.let { error -> item { Text(error, color = MaterialTheme.colorScheme.error) } }
            item { TranscriptResultContent(state, platform) }
        }
        Surface(tonalElevation = 2.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                TranscriptionControls(state, onAction, platform)
            }
        }
    }
}

@Composable
private fun ModePicker(
    state: TranscriptionUiState,
    onAction: (TranscriptionAction) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(R.string.transcription_file, R.string.transcription_live).forEachIndexed { index, label ->
            SegmentedButton(
                selected = state.form.live == (index == 1),
                enabled = !state.busy,
                onClick = { onAction(TranscriptionAction.Edit(state.form.copy(live = index == 1))) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
            ) { Text(stringResource(label)) }
        }
    }
}

@Composable
private fun TranscriptionModelPicker(
    state: TranscriptionUiState,
    onAction: (TranscriptionAction) -> Unit,
) {
    GaiaChoicePicker(
        stringResource(R.string.transcription_model),
        state.form.modelId,
        state.models.map { GaiaChoice(it.id, it.displayName, it.id) },
        enabled = !state.busy && !state.loading,
    ) {
        onAction(TranscriptionAction.Edit(state.form.copy(modelId = it)))
    }
}

@Composable
private fun TranscriptionControls(
    state: TranscriptionUiState,
    onAction: (TranscriptionAction) -> Unit,
    platform: TranscriptionPlatformActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.busy) Text(stringResource(R.string.transcription_status, phaseLabel(state.phase), state.elapsedSeconds))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!state.busy) {
                Button({
                    if (state.form.live &&
                        state.form.microphone
                    ) {
                        platform.microphone(TranscriptionAction.Start)
                    } else {
                        onAction(TranscriptionAction.Start)
                    }
                }, enabled = !state.loading && state.model != null) { Text(stringResource(R.string.transcription_start)) }
            }
            if (state.phase in
                setOf(TranscriptPhase.Recording, TranscriptPhase.Listening)
            ) {
                OutlinedButton({ onAction(TranscriptionAction.Stop) }) {
                    Text(stringResource(R.string.transcription_stop))
                }
            }
            if (state.canCommit) {
                OutlinedButton({ onAction(TranscriptionAction.Commit) }) { Text(stringResource(R.string.transcription_commit)) }
            }
            if (state.busy) TextButton({ onAction(TranscriptionAction.Cancel) }) { Text(stringResource(R.string.transcription_cancel)) }
        }
    }
}

@Composable
private fun TranscriptResultContent(
    state: TranscriptionUiState,
    platform: TranscriptionPlatformActions,
) {
    if (state.result.text.isBlank()) return
    val timedWords = state.result.words.filter { it.startSeconds != null || it.endSeconds != null }
    var wordTimings by rememberSaveable { mutableStateOf(false) }
    var segments by rememberSaveable { mutableStateOf(false) }
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.transcription_result), style = MaterialTheme.typography.titleMedium)
            state.resultModelId?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            TranscriptText(state)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GaiaCopyButton(state.result.text, stringResource(R.string.transcription_copy))
                TextButton({ platform.export(false) }) { Text(stringResource(R.string.transcription_export_text)) }
                TextButton({ platform.export(true) }) { Text(stringResource(R.string.transcription_export_json)) }
                if (timedWords.isNotEmpty()) {
                    TextButton({ wordTimings = true }) { Text(stringResource(R.string.transcription_word_timings)) }
                }
                if (state.result.segments.isNotEmpty()) {
                    TextButton(
                        { segments = true },
                    ) { Text(stringResource(R.string.transcription_segments)) }
                }
            }
        }
    }
    if (wordTimings && timedWords.isNotEmpty()) {
        TranscriptSegmentsDialog(timedWords, wordTimings = true) { wordTimings = false }
    }
    if (segments) TranscriptSegmentsDialog(state.result.segments) { segments = false }
}

@Composable
private fun TranscriptText(state: TranscriptionUiState) {
    if (state.resultLive) {
        val finalized = state.result.segments.joinToString("\n") { it.text }
        if (finalized.isNotBlank()) Text(finalized)
        if (state.provisionalText.isNotBlank()) {
            Text(stringResource(R.string.transcription_provisional), style = MaterialTheme.typography.labelMedium)
            Text(state.provisionalText, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        if (state.provisional) Text(stringResource(R.string.transcription_provisional), style = MaterialTheme.typography.labelMedium)
        Text(state.result.text)
    }
}

private val TranscriptionUiState.canCommit: Boolean get() =
    phase == TranscriptPhase.Listening && model?.liveBehavior == "committed-turn"

@Composable
private fun phaseLabel(phase: TranscriptPhase): String = stringResource(PHASE_LABELS.getValue(phase))

private val PHASE_LABELS =
    mapOf(
        TranscriptPhase.Importing to R.string.transcription_importing,
        TranscriptPhase.Recording to R.string.transcription_recording,
        TranscriptPhase.Connecting to R.string.transcription_connecting,
        TranscriptPhase.Listening to R.string.transcription_listening,
        TranscriptPhase.Transcribing to R.string.transcription_transcribing,
        TranscriptPhase.Finalizing to R.string.transcription_finalizing,
        TranscriptPhase.Completed to R.string.transcription_completed,
        TranscriptPhase.Incomplete to R.string.transcription_incomplete,
        TranscriptPhase.Idle to R.string.transcription_idle,
    )
