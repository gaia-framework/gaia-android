package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

data class MessageInputState(
    val text: String,
    val sending: Boolean,
    val canSend: Boolean,
    val attachmentCount: Int = 0,
    val canAddPhotos: Boolean = true,
    val canAddAudio: Boolean = true,
    val canAddVideo: Boolean = true,
    val uploading: Boolean = false,
)

data class MessageInputActions(
    val onTextChanged: (String) -> Unit,
    val onSubmit: () -> Unit,
    val onPhotos: () -> Unit,
    val onCamera: () -> Unit,
    val onVideo: (() -> Unit)? = null,
    val onChooseComputer: (() -> Unit)? = null,
    val onOpenDesktop: (() -> Unit)? = null,
    val onAudio: (() -> Unit)? = null,
    val onRecord: (() -> Unit)? = null,
)

/** A multiline composer with compact attachment actions and an accessible send/stop control. */
@Composable
fun GaiaMessageInput(
    state: MessageInputState,
    actions: MessageInputActions,
    inputModifier: Modifier = Modifier,
) {
    val input = rememberMessageEditorValue(state.text)
    val value = input.value.copy(text = state.text)
    SideEffect { input.value = value }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val onValueChange: (TextFieldValue) -> Unit = {
        input.value = it
        if (it.text != state.text) actions.onTextChanged(it.text)
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AttachmentMenu(state, actions)
        CompactMessageField(value, { if (!expanded) onValueChange(it) }, {
            val selection = input.value.selection
            focus.clearFocus()
            input.value = input.value.copy(selection = selection)
            expanded = true
        }, inputModifier.weight(1f))
        MessageSubmitButton(state, actions.onSubmit)
    }
    if (expanded) {
        ExpandedMessageEditor(state, value, { if (expanded) onValueChange(it) }, { expanded = false }) {
            if (!state.sending) expanded = false
            actions.onSubmit()
        }
    }
}

@Composable
internal fun MessageSubmitButton(
    state: MessageInputState,
    onSubmit: () -> Unit,
) {
    val label =
        when {
            state.uploading -> R.string.gaia_ui_stop_upload
            state.sending -> R.string.gaia_ui_stop_response
            else -> R.string.gaia_ui_send_message
        }
    GaiaFilledIconButton(
        label = stringResource(label),
        icon = if (state.sending) Icons.Outlined.Stop else Icons.Filled.ArrowUpward,
        onClick = onSubmit,
        enabled = state.sending || state.canSend,
    )
}

@Composable
private fun AttachmentMenu(
    state: MessageInputState,
    actions: MessageInputActions,
) {
    val photosEnabled = !state.sending && state.canAddPhotos
    val hasDesktopActions = actions.onOpenDesktop != null || actions.onChooseComputer != null
    val enabled = !state.sending || hasDesktopActions
    var expanded by remember { mutableStateOf(false) }
    Box {
        GaiaIconButton(stringResource(R.string.gaia_ui_add_attachment), Icons.Outlined.Add, { expanded = true }, enabled = enabled)
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.gaia_ui_photos)) },
                enabled = photosEnabled,
                leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null) },
                onClick = {
                    expanded = false
                    actions.onPhotos()
                },
            )
            MediaAttachmentMenuItems(actions, state) { expanded = false }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.gaia_ui_camera)) },
                enabled = photosEnabled,
                leadingIcon = { Icon(Icons.Outlined.CameraAlt, contentDescription = null) },
                onClick = {
                    expanded = false
                    actions.onCamera()
                },
            )
            if (hasDesktopActions) HorizontalDivider()
            actions.onChooseComputer?.let { choose ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.gaia_ui_choose_computer)) },
                    onClick = {
                        expanded = false
                        choose()
                    },
                )
            }
            actions.onOpenDesktop?.let { open ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.gaia_ui_open_desktop)) },
                    onClick = {
                        expanded = false
                        open()
                    },
                )
            }
        }
    }
}

@Composable
private fun MediaAttachmentMenuItems(
    actions: MessageInputActions,
    state: MessageInputState,
    dismiss: () -> Unit,
) {
    val audioEnabled = !state.sending && state.canAddAudio
    val videoEnabled = !state.sending && state.canAddVideo
    MediaMenuItem(actions.onAudio, R.string.gaia_ui_attach_audio, Icons.Outlined.AudioFile, audioEnabled, dismiss)
    MediaMenuItem(actions.onRecord, R.string.gaia_ui_record_audio, Icons.Outlined.Mic, audioEnabled, dismiss)
    MediaMenuItem(actions.onVideo, R.string.gaia_ui_attach_video, Icons.Outlined.Videocam, videoEnabled, dismiss)
}

@Composable
private fun MediaMenuItem(
    action: (() -> Unit)?,
    label: Int,
    icon: ImageVector,
    enabled: Boolean,
    dismiss: () -> Unit,
) {
    if (action == null) return
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        enabled = enabled,
        onClick = {
            dismiss()
            action()
        },
    )
}
