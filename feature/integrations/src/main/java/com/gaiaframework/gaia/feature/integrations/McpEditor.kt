package com.gaiaframework.gaia.feature.integrations

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation

@Composable
internal fun McpEditor(
    form: McpEndpointDraft,
    state: McpState,
    change: (McpEndpointDraft.() -> McpEndpointDraft) -> Unit,
    close: () -> Unit,
    save: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.busy) close() },
        title = { Text(form.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EndpointFields(form, change)
                state.error?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(enabled = form.canSave && !state.busy, onClick = save) { Text("Save") }
        },
        dismissButton = { TextButton(enabled = !state.busy, onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun McpField(
    label: String,
    value: String,
    update: (String) -> Unit,
) {
    OutlinedTextField(value, update, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) })
}

@Composable
private fun OriginPicker(
    origins: List<String>,
    selected: String,
    select: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Text("Approved origin")
    TextButton(onClick = { open = true }) { Text(selected) }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        origins.forEach { item ->
            DropdownMenuItem(text = { Text(item) }, onClick = {
                select(item)
                open = false
            })
        }
    }
}

@Composable
private fun EndpointFields(
    form: McpEndpointDraft,
    change: (McpEndpointDraft.() -> McpEndpointDraft) -> Unit,
) {
    McpField("Connection name", form.label) { value -> change { copy(label = value.take(60)) } }
    if (form.chooseOrigin) OriginPicker(form.origins, form.origin) { value -> change { copy(origin = value) } }
    if (form.endpoint != null) {
        Text(form.endpoint.url)
    } else {
        McpField(if (form.chooseOrigin) "Endpoint path" else "Public HTTPS URL", form.address) { value ->
            change {
                copy(address = value.take(2048))
            }
        }
    }
    McpField("Tool names, separated by commas", form.tools) { value -> change { copy(tools = value) } }
    // The retained draft owns the credential. Keep the text field's internal state out of the saved-instance-state bundle.
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        OutlinedTextField(
            form.token,
            { value -> change { copy(token = value.take(8192)) } },
            label = { Text("Bearer token (optional)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            visualTransformation = PasswordVisualTransformation(),
        )
    }
    if (form.endpoint != null) Text("Re-enter your token to keep using it. Saving a blank token removes it.")
}
