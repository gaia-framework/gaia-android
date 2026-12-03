package com.gaiaframework.gaia.feature.devices

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
internal fun DeviceRuleScreen(
    editor: DeviceRuleEditor,
    saving: Boolean,
    devices: List<ConnectedDevice>,
    onAction: (DevicesAction) -> Unit,
) {
    var changed by rememberSaveable(editor.id) { mutableStateOf(false) }
    var discard by rememberSaveable(editor.id) { mutableStateOf(false) }
    val close = { if (changed) discard = true else onAction(DevicesAction.CloseRule) }
    val update: (DevicesAction) -> Unit = { action ->
        if (!saving) {
            changed = true
            onAction(action)
        }
    }
    BackHandler { if (!saving) close() }

    RuleForm(editor, saving, devices, RuleFormActions(update, close, { onAction(DevicesAction.SaveRule) }))
    if (discard) {
        ConfirmationDialog("Discard changes?", "Your unsaved rule changes will be lost.", onConfirm = {
            discard = false
            onAction(DevicesAction.CloseRule)
        }, onDismiss = { discard = false })
    }
}

private data class RuleFormActions(
    val update: (DevicesAction) -> Unit,
    val close: () -> Unit,
    val save: () -> Unit,
)

@Composable
private fun RuleForm(
    editor: DeviceRuleEditor,
    saving: Boolean,
    devices: List<ConnectedDevice>,
    actions: RuleFormActions,
) {
    val canEdit = !saving
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GaiaIconButton(stringResource(R.string.gaia_devices_close_rule_editor), Icons.Outlined.Close, actions.close, enabled = !saving)
            Text(
                if (editor.id == null) "Create event rule" else "Edit event rule",
                Modifier.weight(1f).padding(horizontal = 8.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            Button(onClick = actions.save, enabled = canEdit) {
                Text(if (saving) stringResource(R.string.gaia_devices_saving) else stringResource(R.string.gaia_devices_save))
            }
        }
        if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        editor.error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            RuleTriggerFields(editor, devices, canEdit, actions.update)
            RuleConditionFields(editor, canEdit, actions.update)
            RuleEffectsContent(editor, devices, canEdit, actions.update)
            RuleSafetyFields(editor, canEdit, actions.update)
        }
    }
}
