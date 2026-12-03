package com.gaiaframework.gaia.feature.speech

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.model.SpeechClip
import com.gaiaframework.gaia.core.ui.GaiaDialogContent

@Composable
internal fun DeleteSpeechClipDialog(
    clip: SpeechClip,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gaia_speech_delete_speech_clip)) },
        text = {
            GaiaDialogContent {
                Text(
                    stringResource(R.string.gaia_speech_value_will_be_permanently_deleted_from_this_device, clip.displayName),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.gaia_speech_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_speech_cancel)) } },
    )
}

@Composable
internal fun SpeechClipDialogs(
    renameClip: SpeechClip?,
    deleteClip: SpeechClip?,
    clearHistory: Boolean,
    onAction: (SpeechAction) -> Unit,
    onDismiss: () -> Unit,
) {
    renameClip?.let { clip ->
        RenameClipDialog(clip, onDismiss) { name ->
            onAction(SpeechAction.Rename(clip.id, name))
            onDismiss()
        }
    }
    deleteClip?.let { clip ->
        DeleteSpeechClipDialog(clip, onDismiss) {
            onAction(SpeechAction.Delete(clip.id))
            onDismiss()
        }
    }
    if (clearHistory) {
        ConfirmClearDialog(onDismiss) {
            onAction(SpeechAction.Clear)
            onDismiss()
        }
    }
}

@Composable
private fun RenameClipDialog(
    clip: SpeechClip,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember(clip.id) { mutableStateOf(clip.displayName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gaia_speech_rename_clip)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.gaia_speech_clip_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.gaia_speech_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_speech_cancel)) } },
    )
}

@Composable
private fun ConfirmClearDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gaia_speech_clear_speech_history)) },
        text = { Text(stringResource(R.string.gaia_speech_delete_all_description)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
            ) { Text(stringResource(R.string.gaia_speech_delete_all), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_speech_cancel)) } },
    )
}
