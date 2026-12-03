package com.gaiaframework.gaia.feature.devices

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField
import java.time.ZoneId

@Composable
internal fun RuleConditionFields(
    editor: DeviceRuleEditor,
    enabled: Boolean,
    onAction: (DevicesAction) -> Unit,
) {
    val change: (DeviceRuleEditor) -> Unit = { onAction(DevicesAction.UpdateRule(it.copy(error = null))) }
    DeviceSection(stringResource(R.string.rule_only_if)) {
        if (editor.conditionOperator !in SUPPORTED_RULE_CONDITIONS) {
            Text(stringResource(R.string.rule_unknown_condition))
        } else {
            RuleChoice(
                stringResource(R.string.rule_condition),
                editor.conditionOperator,
                listOf(
                    "" to stringResource(R.string.rule_always),
                    "payload_equals" to stringResource(R.string.rule_value_equals),
                    "number_greater_than" to stringResource(R.string.rule_number_greater),
                    "number_less_than" to stringResource(R.string.rule_number_less),
                    "time_window" to stringResource(R.string.rule_time_window),
                ),
                enabled,
            ) { change(editor.copy(conditionOperator = it)) }
            if (editor.conditionOperator == "time_window") {
                RuleTimeFields(editor, enabled, change)
            } else if (editor.conditionOperator.isNotBlank()) {
                RuleValueFields(editor, enabled, change)
            }
        }
    }
}

@Composable
private fun RuleTimeFields(
    editor: DeviceRuleEditor,
    enabled: Boolean,
    change: (DeviceRuleEditor) -> Unit,
) {
    val zones = androidx.compose.runtime.remember { ZoneId.getAvailableZoneIds().sorted() }
    GaiaChoicePicker(
        stringResource(R.string.rule_timezone),
        editor.timezone,
        listOf(GaiaChoice("", stringResource(R.string.rule_timezone_default))) + zones.map { GaiaChoice(it, it) },
        enabled,
    ) {
        change(editor.copy(timezone = it))
    }
    OutlinedTextField(
        editor.startTime,
        { change(editor.copy(startTime = it)) },
        enabled = enabled,
        singleLine = true,
        label = { Text(stringResource(R.string.rule_start_time)) },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        editor.endTime,
        { change(editor.copy(endTime = it)) },
        enabled = enabled,
        singleLine = true,
        label = { Text(stringResource(R.string.rule_end_time)) },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RuleValueFields(
    editor: DeviceRuleEditor,
    enabled: Boolean,
    change: (DeviceRuleEditor) -> Unit,
) {
    OutlinedTextField(
        editor.conditionPath,
        { change(editor.copy(conditionPath = it)) },
        enabled = enabled,
        label = { Text(stringResource(R.string.gaia_devices_payload_path)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    if (editor.conditionOperator == "payload_equals") {
        RuleChoice(
            stringResource(R.string.rule_value_type),
            editor.conditionValueKind,
            listOf(
                "text" to stringResource(R.string.rule_text),
                "number" to stringResource(R.string.rule_number),
                "boolean" to stringResource(R.string.rule_boolean),
                "json" to stringResource(R.string.rule_json),
            ),
            enabled,
        ) {
            change(editor.copy(conditionValueKind = it, conditionValue = if (it == "boolean") "true" else editor.conditionValue))
        }
    }
    if (editor.conditionOperator == "payload_equals" && editor.conditionValueKind == "boolean") {
        RuleChoice(stringResource(R.string.rule_value), editor.conditionValue, listOf("true" to "true", "false" to "false"), enabled) {
            change(editor.copy(conditionValue = it))
        }
    } else {
        GaiaExpandableTextField(
            editor.conditionValue,
            { change(editor.copy(conditionValue = it)) },
            stringResource(R.string.rule_value),
            enabled = enabled,
        )
    }
}
