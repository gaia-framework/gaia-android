package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ExpandedMessageEditor(
    state: MessageInputState,
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    ExpandedEditorDialog(
        title = stringResource(R.string.gaia_ui_write_message),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("expanded-message-editor"),
    ) {
        MessageEditorToolbar(state, onDismiss, onSubmit)
        HorizontalDivider()
        ExpandedMessageField(value, onValueChange, focus, Modifier.weight(1f))
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}

@Composable
private fun MessageEditorToolbar(
    state: MessageInputState,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        GaiaIconButton(stringResource(R.string.gaia_ui_collapse_message), Icons.Outlined.CloseFullscreen, onDismiss)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(
                stringResource(R.string.gaia_ui_message),
                Modifier.semantics {
                    heading()
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge,
            )
            val attachments = state.attachmentCount
            if (attachments > 0) {
                Text(
                    pluralStringResource(R.plurals.gaia_ui_attachments_selected, attachments, attachments),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        MessageSubmitButton(state, onSubmit)
    }
}

@Composable
private fun ExpandedMessageField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    focus: FocusRequester,
    modifier: Modifier,
) {
    val inputLabel = stringResource(R.string.gaia_ui_message_gaia)
    BasicTextField(
        value,
        onValueChange,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier =
            modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxWidth()
                .focusRequester(focus)
                .testTag("expanded-message-input")
                .semantics { contentDescription = inputLabel },
        decorationBox = { inner ->
            Box {
                if (value.text.isEmpty()) {
                    Text(
                        stringResource(R.string.gaia_ui_message_gaia),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                inner()
            }
        },
    )
}
