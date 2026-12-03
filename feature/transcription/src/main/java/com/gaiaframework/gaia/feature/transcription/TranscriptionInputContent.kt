package com.gaiaframework.gaia.feature.transcription

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun TranscriptionInputContent(
    state: TranscriptionUiState,
    onAction: (TranscriptionAction) -> Unit,
    platform: TranscriptionPlatformActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.form.live) {
            TranscriptToggle(stringResource(R.string.transcription_use_microphone), state.form.microphone, !state.busy) {
                onAction(TranscriptionAction.Edit(state.form.copy(microphone = it)))
            }
        }
        if (!state.form.live || !state.form.microphone) {
            state.audio?.let { Text(stringResource(R.string.transcription_selected_file, it.name, (it.byteCount + 1_023) / 1_024)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    platform.importAudio,
                    enabled = !state.busy && !state.loading,
                ) { Text(stringResource(R.string.transcription_choose_audio)) }
                if (!state.form.live) {
                    OutlinedButton(
                        { platform.microphone(TranscriptionAction.Record) },
                        enabled =
                            !state.busy && !state.loading,
                    ) {
                        Text(stringResource(R.string.transcription_record_note))
                    }
                }
            }
            Text(stringResource(R.string.transcription_note_limit))
        }
    }
}
