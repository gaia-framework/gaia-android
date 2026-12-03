package com.gaiaframework.gaia.feature.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
internal fun CameraDialogs(
    state: CameraUiState,
    onAction: (CameraAction) -> Unit,
    navigation: CameraNavigation,
) {
    if (state.stopCandidate != null) {
        AlertDialog(
            onDismissRequest = { if (state.busy == null) onAction(CameraAction.DismissStop) },
            title = { Text(stringResource(R.string.camera_stop_stream)) },
            text = {
                GaiaDialogContent {
                    Text(stringResource(R.string.camera_stop_confirmation))
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton({ onAction(CameraAction.ConfirmStop) }, enabled = state.busy == null) {
                    Text(stringResource(R.string.camera_stop))
                }
            },
            dismissButton = {
                TextButton({ onAction(CameraAction.DismissStop) }, enabled = state.busy == null) {
                    Text(stringResource(R.string.camera_cancel))
                }
            },
        )
    }
    state.analysis?.let { CameraAnalysisDialog(it, state.busy != null, state.error, onAction) }
    state.viewer?.let { CameraViewerDialog(it, onAction, navigation) }
}

@Composable
private fun CameraAnalysisDialog(
    form: CameraAnalysisForm,
    busy: Boolean,
    error: String?,
    onAction: (CameraAction) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onAction(CameraAction.DismissAnalysis) },
        title = { Text(stringResource(R.string.camera_analyze)) },
        text = {
            GaiaDialogContent {
                GaiaExpandableTextField(
                    form.prompt,
                    { onAction(CameraAction.EditAnalysis(form.copy(prompt = it))) },
                    stringResource(R.string.camera_analysis_prompt),
                    enabled = !busy,
                )
                GaiaChoicePicker(
                    stringResource(R.string.camera_frames),
                    form.frameCount,
                    (1..5).map { GaiaChoice(it.toString(), it.toString()) },
                    !busy,
                ) {
                    onAction(CameraAction.EditAnalysis(form.copy(frameCount = it)))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(form.retainEvidence, { onAction(CameraAction.EditAnalysis(form.copy(retainEvidence = it))) }, enabled = !busy)
                    Text(stringResource(R.string.camera_retain_evidence))
                }
                Text(stringResource(R.string.camera_analysis_hint))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton({ onAction(CameraAction.Analyze) }, enabled = !busy && form.prompt.trim().length in 1..8_000) {
                Text(stringResource(R.string.camera_analyze))
            }
        },
        dismissButton = {
            TextButton({ onAction(CameraAction.DismissAnalysis) }, enabled = !busy) { Text(stringResource(R.string.camera_cancel)) }
        },
    )
}

@Composable
private fun CameraViewerDialog(
    viewer: CameraViewerState,
    onAction: (CameraAction) -> Unit,
    navigation: CameraNavigation,
) {
    Dialog(
        onDismissRequest = { onAction(CameraAction.CloseViewer) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GaiaIconButton(
                        stringResource(R.string.camera_close_viewer),
                        Icons.Outlined.Close,
                        { onAction(CameraAction.CloseViewer) },
                    )
                    Text(stringResource(R.string.camera_live_view), style = MaterialTheme.typography.titleLarge)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (viewer.error) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(stringResource(R.string.camera_viewer_failed))
                            Button({ onAction(CameraAction.Watch) }) { Text(stringResource(R.string.camera_retry_viewer)) }
                        }
                    } else {
                        navigation.viewer(viewer.grant) { onAction(CameraAction.ViewerFailed) }
                    }
                }
                Text(stringResource(R.string.camera_close_hint), Modifier.padding(16.dp))
            }
        }
    }
}
