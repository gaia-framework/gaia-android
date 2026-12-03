package com.gaiaframework.gaia.feature.devices

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.model.DeviceActionParameter
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Composable
internal fun RuleDeviceActionFields(
    form: DeviceRuleEffectEditor,
    capabilities: RuleEffectCapabilities,
    enabled: Boolean,
    change: (DeviceRuleEffectEditor) -> Unit,
) {
    RuleEffectTargetFields(form, capabilities, enabled, change)
    val actions = capabilities.actions(form)
    RuleChoice(stringResource(R.string.rule_device_action), form.action, actions.map { it to it }, enabled) {
        change(form.copy(action = it, payload = "{}", parameterEdits = emptyMap()))
    }
    if (form.action.isNotBlank() && form.action !in actions) Text(stringResource(R.string.rule_action_unavailable))
    val descriptor = capabilities.descriptor(form)
    if (descriptor?.parameters.isNullOrEmpty()) {
        GaiaExpandableTextField(
            form.payload,
            { change(form.copy(payload = it, parameterEdits = emptyMap())) },
            stringResource(R.string.rule_payload),
            enabled = enabled,
        )
    } else {
        descriptor?.parameters?.forEach { parameter -> RuleActionParameterField(parameter, form, enabled, change) }
    }
    RuleChoice(
        stringResource(R.string.rule_permission),
        form.requiredPermission,
        listOf(
            "" to stringResource(R.string.rule_default),
            "read" to stringResource(R.string.rule_permission_read),
            "write" to stringResource(R.string.rule_permission_write),
            "shell" to stringResource(R.string.rule_permission_shell),
            "gui" to stringResource(R.string.rule_permission_gui),
        ),
        enabled,
    ) { change(form.copy(requiredPermission = it)) }
    RuleNumber(stringResource(R.string.rule_timeout), form.timeoutMs, enabled) { change(form.copy(timeoutMs = it)) }
}

@Composable
internal fun RuleEffectTargetFields(
    form: DeviceRuleEffectEditor,
    capabilities: RuleEffectCapabilities,
    enabled: Boolean,
    change: (DeviceRuleEffectEditor) -> Unit,
) {
    RuleChoice(
        stringResource(R.string.rule_target),
        form.targetKind,
        listOf(
            "event_device" to stringResource(R.string.rule_event_device),
            "device" to stringResource(R.string.rule_specific_device),
        ),
        enabled,
    ) {
        change(form.copy(targetKind = it))
    }
    if (form.targetKind == "device") {
        RuleChoice(
            stringResource(R.string.rule_target_device),
            form.targetDeviceId,
            capabilities.devices.map { it.id to it.name },
            enabled,
        ) { change(form.copy(targetDeviceId = it)) }
    }
    if (capabilities.targets(form).isEmpty()) Text(stringResource(R.string.rule_target_hint))
}

@Composable
private fun RuleActionParameterField(
    parameter: DeviceActionParameter,
    form: DeviceRuleEffectEditor,
    enabled: Boolean,
    change: (DeviceRuleEffectEditor) -> Unit,
) {
    val label = parameter.label + if (parameter.required) " *" else ""
    val value = form.parameterValue(parameter)
    val edit: (String) -> Unit = { change(form.copy(parameterEdits = form.parameterEdits + (parameter.name to it))) }
    when (parameter.type) {
        "boolean" ->
            RuleChoice(
                label,
                value,
                listOf("" to stringResource(R.string.rule_not_set), "true" to "true", "false" to "false"),
                enabled,
                edit,
            )
        "enum" ->
            RuleChoice(
                label,
                value,
                listOf("" to stringResource(R.string.rule_not_set)) + parameter.options.map { it.value.toString() to it.label },
                enabled,
                edit,
            )
        "string", "number", "integer" ->
            OutlinedTextField(
                value,
                edit,
                label = { Text(label) },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3,
            )
        else -> Text(stringResource(R.string.rule_parameter_read_only, parameter.label))
    }
    parameter.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    parameter.unit?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
}

private fun DeviceRuleEffectEditor.parameterValue(parameter: DeviceActionParameter): String {
    parameterEdits[parameter.name]?.let { return it }
    val objectValue = runCatching { Json.parseToJsonElement(payload) as? JsonObject }.getOrNull()
    val value = objectValue?.get(parameter.name) ?: parameter.defaultValue ?: return ""
    return if (parameter.type == "enum") value.toString() else (value as? JsonPrimitive)?.content ?: value.toString()
}
