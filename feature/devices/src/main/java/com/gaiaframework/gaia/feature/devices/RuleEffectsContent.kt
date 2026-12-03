package com.gaiaframework.gaia.feature.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
internal fun RuleEffectsContent(
    editor: DeviceRuleEditor,
    devices: List<ConnectedDevice>,
    enabled: Boolean,
    onAction: (DevicesAction) -> Unit,
) {
    var expanded by rememberSaveable(editor.id) { mutableStateOf(editor.effects.firstOrNull()?.key) }
    var remove by rememberSaveable(editor.id) { mutableStateOf<String?>(null) }
    val capabilities = RuleEffectCapabilities(editor, devices)
    val change: (List<DeviceRuleEffectEditor>) -> Unit = { onAction(DevicesAction.UpdateRule(editor.copy(effects = it, error = null))) }
    DeviceSection(pluralStringResource(R.plurals.rule_actions, editor.effects.size, editor.effects.size)) {
        Text(stringResource(R.string.rule_order_hint))
        editor.effects.forEachIndexed { index, effect ->
            val item = RuleEffectItem(effect, index, editor.effects.size, enabled, expanded == effect.key)
            RuleEffectCard(
                item,
                capabilities,
                RuleEffectActions(
                    change = { edited -> change(editor.effects.map { if (it.key == effect.key) edited else it }) },
                    move = { difference -> change(editor.effects.moved(index, difference)) },
                    remove = { remove = effect.key },
                    expand = { expanded = if (expanded == effect.key) null else effect.key },
                ),
            )
        }
        OutlinedButton({
            val added = DeviceRuleEffectEditor()
            expanded = added.key
            change(editor.effects + added)
        }, enabled = enabled && editor.effects.size < 10) { Text(stringResource(R.string.rule_add_action)) }
    }
    if (remove != null) {
        ConfirmationDialog(stringResource(R.string.rule_remove_action), stringResource(R.string.rule_remove_hint), {
            if (enabled && editor.effects.size > 1) change(editor.effects.filterNot { it.key == remove })
            remove = null
        }, { remove = null })
    }
}

private data class RuleEffectItem(
    val form: DeviceRuleEffectEditor,
    val index: Int,
    val count: Int,
    val enabled: Boolean,
    val expanded: Boolean,
)

private data class RuleEffectActions(
    val change: (DeviceRuleEffectEditor) -> Unit,
    val move: (Int) -> Unit,
    val remove: () -> Unit,
    val expand: () -> Unit,
)

@Composable
private fun RuleEffectCard(
    item: RuleEffectItem,
    capabilities: RuleEffectCapabilities,
    actions: RuleEffectActions,
) {
    val effect = item.form
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RuleEffectHeader(item, actions)
            if (item.expanded) {
                if (!effect.editable) {
                    Text(stringResource(R.string.rule_unknown_effect))
                } else {
                    RuleChoice(
                        stringResource(R.string.rule_action),
                        effect.type,
                        SUPPORTED_RULE_EFFECTS.map { it to ruleEffectTitle(it) },
                        item.enabled,
                    ) {
                        actions.change(effect.changeType(it))
                    }
                    RuleEffectSettings(effect, capabilities, item.enabled, actions.change)
                    RuleEffectCommonFields(effect, item.enabled, actions.change)
                }
            }
        }
    }
}

@Composable
private fun RuleEffectHeader(
    item: RuleEffectItem,
    actions: RuleEffectActions,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.rule_step_title, item.index + 1, ruleEffectTitle(item.form.type)),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            GaiaIconButton(
                stringResource(if (item.expanded) R.string.rule_collapse_action else R.string.rule_expand_action),
                if (item.expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                actions.expand,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GaiaIconButton(
                stringResource(R.string.rule_move_up),
                Icons.Outlined.KeyboardArrowUp,
                { actions.move(-1) },
                enabled = item.enabled && item.index > 0,
            )
            GaiaIconButton(
                stringResource(R.string.rule_move_down),
                Icons.Outlined.KeyboardArrowDown,
                { actions.move(1) },
                enabled = item.enabled && item.index < item.count - 1,
            )
            GaiaIconButton(
                stringResource(R.string.rule_remove_action),
                Icons.Outlined.DeleteOutline,
                actions.remove,
                enabled = item.enabled && item.count > 1 && item.form.editable,
            )
        }
    }
}

@Composable
private fun RuleEffectSettings(
    effect: DeviceRuleEffectEditor,
    capabilities: RuleEffectCapabilities,
    enabled: Boolean,
    change: (DeviceRuleEffectEditor) -> Unit,
) {
    when (effect.type) {
        "notify", "post_message", "run_ai" -> RuleContentEffectFields(effect, enabled, change)
        "invoke_device_action" -> RuleDeviceActionFields(effect, capabilities, enabled, change)
        "realtime_media" -> RuleCameraEffectFields(effect, capabilities, enabled, change)
    }
}

@Composable
internal fun ruleEffectTitle(type: String): String =
    stringResource(
        when (type) {
            "notify" -> R.string.rule_notify
            "post_message" -> R.string.rule_post_message
            "run_ai" -> R.string.rule_run_ai
            "invoke_device_action" -> R.string.rule_device_action
            "realtime_media" -> R.string.rule_camera_action
            else -> R.string.rule_other_action
        },
    )

private fun <T> List<T>.moved(
    index: Int,
    difference: Int,
): List<T> {
    val target = index + difference
    if (index !in indices || target !in indices) return this
    return toMutableList().apply { add(target, removeAt(index)) }
}
