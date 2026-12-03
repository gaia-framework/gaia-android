package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue

/** Expanding edits the same host-owned form draft. Only selection and the open flag enter saved UI state. */
@Composable
fun GaiaExpandableTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val input = rememberMessageEditorValue(value)
    val field = input.value.copy(text = value)
    SideEffect { input.value = field }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val change: (TextFieldValue) -> Unit = {
        if (enabled) {
            input.value = it
            if (it.text != value) onValueChange(it.text)
        }
    }
    OutlinedTextField(
        value = field,
        onValueChange = { if (!expanded) change(it) },
        label = { Text(label) },
        minLines = 2,
        maxLines = 5,
        enabled = enabled,
        modifier = modifier.fillMaxWidth(),
        trailingIcon = {
            GaiaIconButton(stringResource(R.string.gaia_ui_expand_field, label), Icons.Outlined.OpenInFull, {
                val selection = input.value.selection
                focus.clearFocus()
                input.value = input.value.copy(selection = selection)
                expanded = true
            }, enabled = enabled)
        },
    )
    if (expanded) ExpandedTextEditor(label, field, enabled, { if (expanded) change(it) }, { expanded = false })
}
