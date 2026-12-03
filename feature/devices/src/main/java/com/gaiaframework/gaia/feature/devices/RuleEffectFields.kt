package com.gaiaframework.gaia.feature.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField

@Composable
internal fun RuleContentEffectFields(
    form: DeviceRuleEffectEditor,
    enabled: Boolean,
    change: (DeviceRuleEffectEditor) -> Unit,
) {
    val delivery =
        mutableListOf(
            "origin_conversation" to stringResource(R.string.rule_origin_conversation),
            "dedicated_conversation" to stringResource(R.string.rule_dedicated_conversation),
        )
    if (form.type == "notify") delivery.add(0, "notification_only" to stringResource(R.string.rule_notification_only))
    RuleChoice(stringResource(R.string.rule_delivery), form.delivery, delivery, enabled) { change(form.copy(delivery = it)) }
    OutlinedTextField(
        form.title,
        { change(form.copy(title = it)) },
        label = { Text(stringResource(R.string.gaia_devices_notification_title)) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
    GaiaExpandableTextField(
        form.message,
        { change(form.copy(message = it)) },
        stringResource(R.string.gaia_devices_message),
        enabled = enabled,
    )
    if (form.type == "run_ai") {
        GaiaExpandableTextField(
            form.instructions,
            { change(form.copy(instructions = it)) },
            stringResource(R.string.gaia_devices_gaia_instructions),
            enabled = enabled,
        )
        RuleEffectSwitch(stringResource(R.string.rule_notify_completion), form.notifyOnCompletion, enabled) {
            change(form.copy(notifyOnCompletion = it))
        }
    }
    if (form.type ==
        "post_message"
    ) {
        RuleEffectSwitch(stringResource(R.string.rule_notify_message), form.notify, enabled) { change(form.copy(notify = it)) }
    }
    if (form.type !=
        "notify"
    ) {
        RuleEffectSwitch(
            stringResource(R.string.rule_include_media),
            form.includeEventMedia,
            enabled,
        ) { change(form.copy(includeEventMedia = it)) }
    }
}

@Composable
internal fun RuleEffectCommonFields(
    form: DeviceRuleEffectEditor,
    enabled: Boolean,
    change: (DeviceRuleEffectEditor) -> Unit,
) {
    var advanced by rememberSaveable(form.key) { mutableStateOf(false) }
    RuleEffectSwitch(stringResource(R.string.rule_effect_enabled), form.enabled, enabled) { change(form.copy(enabled = it)) }
    TextButton({ advanced = !advanced }) { Text(stringResource(if (advanced) R.string.rule_hide_advanced else R.string.rule_advanced)) }
    if (advanced) {
        RuleEffectSwitch(stringResource(R.string.rule_effect_required), form.required, enabled) { change(form.copy(required = it)) }
        Text(stringResource(R.string.rule_required_hint), style = MaterialTheme.typography.bodySmall)
        RuleNumber(stringResource(R.string.rule_effect_delay), form.delaySeconds, enabled) { change(form.copy(delaySeconds = it)) }
        OutlinedTextField(
            form.label,
            { change(form.copy(label = it)) },
            label = { Text(stringResource(R.string.rule_effect_label)) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun RuleEffectSwitch(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}
