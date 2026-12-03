package com.gaiaframework.gaia.core.ui.voice

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.R

@Composable
internal fun VoiceRecordingCollectionActions(
    session: VoiceSessionState,
    review: VoiceReviewState,
    ended: Boolean,
    onReview: (VoiceReviewAction) -> Unit,
) {
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            val selection = pending
            pending = null
            selection.exportAction(session.sessionId, uri?.toString())?.let(onReview)
        }
    for (kind in listOf("full_call", "assistant")) {
        val recordings = session.collection(kind)

        if (recordings.isEmpty()) continue

        val label = kind.recordingLabel()
        TextButton(enabled = ended, onClick = { onReview(VoiceReviewAction.ReplayMany(recordings.mapNotNull { it.mediaId })) }) {
            Text(stringResource(R.string.gaia_ui_play_all_value, label))
        }
        TextButton(enabled = !review.exporting && pending == null, onClick = {
            session.sessionId?.let {
                pending = it to kind
                save.launch("gaia-voice-$kind.zip")
            }
        }) { Text(stringResource(R.string.gaia_ui_export_value, label)) }
    }

    if (review.exporting) {
        TextButton(onClick = {
            onReview(VoiceReviewAction.CancelExport)
        }) { Text(stringResource(R.string.gaia_ui_cancel_export)) }
    }
    Text(stringResource(R.string.gaia_ui_recording_export_description))
}

private fun VoiceSessionState.collection(kind: String) =
    recordings
        .filter { it.kind == kind && it.mediaId != null && it.status in setOf("available", "partial") }
        .sortedWith(compareBy({ it.epoch }, { it.index }))

private fun String.recordingLabel() = if (this == "full_call") "full call" else "GAIA audio"

private fun Pair<String, String>?.exportAction(
    sessionId: String?,
    destination: String?,
): VoiceReviewAction.Export? {
    if (this == null || destination == null || first != sessionId) return null
    return VoiceReviewAction.Export(first, second, destination)
}
