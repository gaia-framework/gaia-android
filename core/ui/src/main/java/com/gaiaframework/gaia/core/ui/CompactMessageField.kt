package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/** Use Material's decoration with the text layout callback needed for wrapped-line expansion. */
@Composable
internal fun CompactMessageField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    var lines by remember { mutableIntStateOf(1) }
    val labelInset =
        with(LocalDensity.current) {
            MaterialTheme.typography.bodySmall.lineHeight
                .toDp() / 2
        }
    BasicTextField(
        value,
        onValueChange,
        modifier =
            modifier
                .semantics(mergeDescendants = true) {}
                .padding(top = labelInset)
                .defaultMinSize(minWidth = OutlinedTextFieldDefaults.MinWidth, minHeight = OutlinedTextFieldDefaults.MinHeight),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        interactionSource = interaction,
        maxLines = 5,
        onTextLayout = { lines = it.lineCount },
        decorationBox = { inner ->
            MessageFieldDecoration(value.text, interaction, if (value.text.contains('\n') || lines > 1) onExpand else null, inner)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageFieldDecoration(
    text: String,
    interaction: MutableInteractionSource,
    onExpand: (() -> Unit)?,
    inner: @Composable () -> Unit,
) {
    OutlinedTextFieldDefaults.DecorationBox(
        value = text,
        innerTextField = inner,
        enabled = true,
        singleLine = false,
        visualTransformation = VisualTransformation.None,
        interactionSource = interaction,
        label = { Text(stringResource(R.string.gaia_ui_message_gaia)) },
        trailingIcon =
            if (onExpand == null) {
                null
            } else {
                { GaiaIconButton(stringResource(R.string.gaia_ui_expand_message), Icons.Outlined.OpenInFull, onExpand) }
            },
        container = {
            OutlinedTextFieldDefaults.Container(
                enabled = true,
                isError = false,
                interactionSource = interaction,
                shape = RoundedCornerShape(24.dp),
            )
        },
    )
}
