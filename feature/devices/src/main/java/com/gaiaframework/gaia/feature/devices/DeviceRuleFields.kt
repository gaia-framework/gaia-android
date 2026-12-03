package com.gaiaframework.gaia.feature.devices

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.ConnectedDevice

@Composable
internal fun RuleTriggerFields(
    editor: DeviceRuleEditor,
    devices: List<ConnectedDevice>,
    enabled: Boolean,
    onAction: (DevicesAction) -> Unit,
) {
    DeviceSection("When") {
        OutlinedTextField(
            editor.name,
            { onAction(DevicesAction.UpdateRule(editor.copy(name = it, error = null))) },
            label = { Text(stringResource(R.string.gaia_devices_rule_name)) },
            singleLine = true,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
        RuleDeviceField(editor, devices, enabled, onAction)
        RuleEventField(editor, devices, enabled, onAction)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = editor.enabled,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = { onAction(DevicesAction.UpdateRule(editor.copy(enabled = it, error = null))) },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.gaia_devices_rule_enabled), Modifier.weight(1f))
            Switch(editor.enabled, onCheckedChange = null, enabled = enabled)
        }
    }
}

@Composable
internal fun RuleSafetyFields(
    editor: DeviceRuleEditor,
    enabled: Boolean,
    onAction: (DevicesAction) -> Unit,
) {
    DeviceSection("Limits") {
        Text(
            stringResource(R.string.gaia_devices_rule_limits_description),
            style = MaterialTheme.typography.bodyMedium,
        )
        RuleNumber("Cooldown seconds", editor.cooldownSeconds, enabled) {
            onAction(DevicesAction.UpdateRule(editor.copy(cooldownSeconds = it, error = null)))
        }
        RuleNumber("Failure backoff seconds", editor.failureBackoffSeconds, enabled) {
            onAction(DevicesAction.UpdateRule(editor.copy(failureBackoffSeconds = it, error = null)))
        }
        RuleNumber("Hourly attempt limit", editor.hourlyAttemptLimit, enabled) {
            onAction(DevicesAction.UpdateRule(editor.copy(hourlyAttemptLimit = it, error = null)))
        }
    }
}

@Composable
internal fun RuleNumber(
    label: String,
    value: String,
    enabled: Boolean,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        onChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun RuleChoice(
    label: String,
    value: String,
    choices: List<Pair<String, String>>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    com.gaiaframework.gaia.core.ui.GaiaChoicePicker(
        label,
        value,
        choices.map {
            com.gaiaframework.gaia.core.ui
                .GaiaChoice(it.first, it.second)
        },
        enabled,
        onSelect,
    )
}

@Composable
private fun RuleDeviceField(
    editor: DeviceRuleEditor,
    devices: List<ConnectedDevice>,
    enabled: Boolean,
    onAction: (DevicesAction) -> Unit,
) {
    var custom by rememberSaveable { mutableStateOf(editor.deviceId.isNotBlank() && devices.none { it.id == editor.deviceId }) }
    RuleChoice("Device", editor.deviceId, listOf("" to "All devices") + devices.map { it.id to it.name }, enabled) {
        custom = false
        onAction(DevicesAction.UpdateRule(editor.copy(deviceId = it, error = null)))
    }
    if (custom) {
        OutlinedTextField(
            editor.deviceId,
            { onAction(DevicesAction.UpdateRule(editor.copy(deviceId = it, error = null))) },
            label = { Text(stringResource(R.string.gaia_devices_device_id)) },
            singleLine = true,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        TextButton(onClick = { custom = true }, enabled = enabled) { Text(stringResource(R.string.gaia_devices_enter_device_id_manually)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuleEventField(
    editor: DeviceRuleEditor,
    devices: List<ConnectedDevice>,
    enabled: Boolean,
    onAction: (DevicesAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val options =
        devices
            .filter { editor.deviceId.isBlank() || it.id == editor.deviceId }
            .flatMap { it.supportedEvents }
            .distinct()
            .sorted()
    ExposedDropdownMenuBox(expanded = expanded && enabled, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            editor.eventType,
            { onAction(DevicesAction.UpdateRule(editor.copy(eventType = it, error = null))) },
            label = { Text(stringResource(R.string.gaia_devices_event_type)) },
            supportingText = { Text(stringResource(R.string.gaia_devices_choose_a_reported_event_or_enter_an_exact_event_type)) },
            trailingIcon = { if (options.isNotEmpty()) ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            singleLine = true,
            enabled = enabled,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (!it.isFocused) expanded = false }
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, enabled),
        )
        ExposedDropdownMenu(expanded = expanded && enabled && options.isNotEmpty(), onDismissRequest = { expanded = false }) {
            options.forEach { event ->
                DropdownMenuItem(text = { Text(event) }, onClick = {
                    expanded = false
                    onAction(DevicesAction.UpdateRule(editor.copy(eventType = event, error = null)))
                })
            }
        }
    }
}
