package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Stop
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

data class MessageInputState(
    val text: String,
    val sending: Boolean,
    val canSend: Boolean,
    val attachmentCount: Int = 0,
)

data class MessageInputActions(
    val onTextChanged: (String) -> Unit,
    val onSubmit: () -> Unit,
    val onPhotos: () -> Unit,
    val onCamera: () -> Unit,
    val onVideo: (() -> Unit)? = null,
    val onChooseComputer: (() -> Unit)? = null,
    val onOpenDesktop: (() -> Unit)? = null,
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
        AttachmentMenu(attachmentsEnabled = !state.sending, actions = actions)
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
    GaiaFilledIconButton(
        label = if (state.sending) stringResource(R.string.gaia_ui_stop_response) else stringResource(R.string.gaia_ui_send_message),
        icon = if (state.sending) Icons.Outlined.Stop else Icons.Filled.ArrowUpward,
        onClick = onSubmit,
        enabled = state.sending || state.canSend,
    )
}

@Composable
private fun AttachmentMenu(
    attachmentsEnabled: Boolean,
    actions: MessageInputActions,
) {
    val enabled = attachmentsEnabled || actions.onOpenDesktop != null || actions.onChooseComputer != null
    var expanded by remember { mutableStateOf(false) }
    Box {
        GaiaIconButton(stringResource(R.string.gaia_ui_add_attachment), Icons.Outlined.Add, { expanded = true }, enabled = enabled)
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.gaia_ui_photos)) },
                enabled = attachmentsEnabled,
                leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null) },
                onClick = {
                    expanded = false
                    actions.onPhotos()
                },
            )
            if (actions.onVideo != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.gaia_ui_attach_video)) },
                    enabled = attachmentsEnabled,
                    onClick = {
                        expanded = false
                        actions.onVideo()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.gaia_ui_camera)) },
                enabled = attachmentsEnabled,
                leadingIcon = { Icon(Icons.Outlined.CameraAlt, contentDescription = null) },
                onClick = {
                    expanded = false
                    actions.onCamera()
                },
            )
            if (actions.onChooseComputer != null || actions.onOpenDesktop != null) HorizontalDivider()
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
