package com.gaiaframework.gaia.feature.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.CameraAnalysis
import com.gaiaframework.gaia.core.model.CameraRecording
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker

@Composable
internal fun CameraSessionContent(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    navigation: CameraNavigation,
) {
    var tab by rememberSaveable(state.selectedId) { mutableStateOf("controls") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { CameraFeedback(state) }
        item { CameraSessionSummary(state) }
        item {
            GaiaChoicePicker(
                stringResource(R.string.camera_section),
                tab,
                listOf(
                    GaiaChoice("controls", stringResource(R.string.camera_controls)),
                    GaiaChoice("recordings", stringResource(R.string.camera_recordings)),
                    GaiaChoice("analyses", stringResource(R.string.camera_analyses)),
                ),
            ) { tab = it }
        }
        when (tab) {
            "recordings" -> {
                if (state.recordings.size >= 100) item { Text(stringResource(R.string.camera_history_recordings_limit)) }
                if (state.recordings.isEmpty()) item { Text(stringResource(R.string.camera_no_recordings)) }
                items(state.recordings, key = { it.id }) { CameraRecordingCard(it, state.busy == null, onAction, navigation.media) }
            }
            "analyses" -> {
                if (state.analyses.size >= 100) item { Text(stringResource(R.string.camera_history_analyses_limit)) }
                if (state.analyses.isEmpty()) item { Text(stringResource(R.string.camera_no_analyses)) }
                items(state.analyses, key = { it.id }) { CameraAnalysisCard(it, navigation.chat) }
            }
            else -> {
                item { CameraStreamControls(state, onAction) }
                state.snapshotMediaId?.let { id ->
                    item {
                        TextButton({ navigation.media(id) }) { Text(stringResource(R.string.camera_open_snapshot)) }
                    }
                }
                item { CameraRecordingControls(state, onAction) }
            }
        }
    }
}

@Composable
private fun CameraSessionSummary(state: CameraUiState) {
    val session = state.session
    if (session == null) {
        Text(stringResource(R.string.camera_session_unavailable))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            state.devices.firstOrNull { it.id == session.deviceId }?.name ?: stringResource(R.string.camera_device),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(stringResource(R.string.camera_session_profile, session.sourceId, session.profileId))
        Text(cameraStateLabel(session.state), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.camera_stream_lifetime, deviceTimestamp(session.maximumEndsAt)),
            style = MaterialTheme.typography.bodySmall,
        )
        if (session.failureCode != null) Text(stringResource(R.string.camera_session_failure), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun CameraStreamControls(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
) {
    val session = state.session ?: return
    val enabled = state.busy == null && !state.loading
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.camera_close_hint))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ onAction(CameraAction.Watch) }, enabled = enabled && session.watchable) { Text(stringResource(R.string.camera_watch)) }
            OutlinedButton({
                onAction(CameraAction.Snapshot)
            }, enabled = enabled && session.watchable) { Text(stringResource(R.string.camera_snapshot)) }
            if (state.capabilities?.visionEnabled ==
                true
            ) {
                OutlinedButton({ onAction(CameraAction.OpenAnalysis) }, enabled = enabled && session.watchable) {
                    Text(stringResource(R.string.camera_analyze))
                }
            }
            if (session.active) {
                OutlinedButton(
                    { onAction(CameraAction.RequestStop(session.id)) },
                    enabled =
                        enabled && session.state != "stopping",
                ) {
                    Text(stringResource(R.string.camera_stop_stream))
                }
            }
        }
    }
}

@Composable
private fun CameraRecordingControls(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
) {
    val enabled = state.busy == null && !state.loading && state.session?.watchable == true
    val active = state.recordings.firstOrNull { it.active }
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.camera_recording), style = MaterialTheme.typography.titleMedium)
            if (active != null) {
                Text(cameraStateLabel(active.state))
                OutlinedButton(
                    { onAction(CameraAction.FinishRecording(active.id)) },
                    enabled =
                        state.busy == null && !state.loading && active.stoppable,
                ) {
                    Text(stringResource(R.string.camera_finish_recording))
                }
            } else {
                OutlinedTextField(
                    state.recordingSeconds,
                    { onAction(CameraAction.RecordingDuration(it)) },
                    singleLine = true,
                    enabled = enabled,
                    label = { Text(stringResource(R.string.camera_recording_seconds)) },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = cameraNumberKeyboard(),
                    isError = state.recordingSeconds.toIntOrNull() !in 5..86_400,
                    supportingText = { Text(stringResource(R.string.camera_recording_range)) },
                )
                Button({ onAction(CameraAction.Record) }, enabled = enabled && state.recordingSeconds.toIntOrNull() in 5..86_400) {
                    Text(stringResource(R.string.camera_record))
                }
            }
            Text(stringResource(R.string.camera_recording_hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CameraRecordingCard(
    recording: CameraRecording,
    enabled: Boolean,
    onAction: (CameraAction) -> Unit,
    open: (String) -> Unit,
) {
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(cameraStateLabel(recording.state), style = MaterialTheme.typography.titleMedium)
            Text(deviceTimestamp(recording.createdAt))
            if (recording.interrupted) Text(stringResource(R.string.camera_recording_interrupted))
            recording.mediaId?.takeIf { recording.state == "ready" }?.let { id ->
                TextButton({ open(id) }) { Text(stringResource(R.string.camera_open_recording)) }
            }
            if (recording.stoppable) {
                OutlinedButton(
                    { onAction(CameraAction.FinishRecording(recording.id)) },
                    enabled =
                    enabled,
                ) {
                    Text(stringResource(R.string.camera_finish_recording))
                }
            }
        }
    }
}

@Composable
private fun CameraAnalysisCard(
    analysis: CameraAnalysis,
    open: (String) -> Unit,
) {
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(cameraStateLabel(analysis.state), style = MaterialTheme.typography.titleMedium)
            Text(analysis.prompt)
            analysis.conversationId?.let { id -> TextButton({ open(id) }) { Text(stringResource(R.string.camera_open_analysis)) } }
        }
    }
}
