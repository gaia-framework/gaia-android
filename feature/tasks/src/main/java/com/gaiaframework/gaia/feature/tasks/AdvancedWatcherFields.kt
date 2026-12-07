package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun AdvancedWatcherFields(
    settings: WatcherSettings,
    creating: Boolean,
    watchingAgain: Boolean,
    change: (WatcherSettings) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide match settings" else "Match settings") }
    if (!expanded) return

    Column(Modifier.selectableGroup()) {
        listOf(
            "condition" to "Whenever it matches",
            "transition" to "When it starts matching",
            "new_match" to "New matching items",
        ).forEach { (value, label) ->
            val selected = settings.behavior == value
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton) {
                    change(settings.copy(behavior = value, baseline = watchingAgain || value != "condition"))
                },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected, onClick = null)
                Text(label)
            }
        }
    }
    WatcherCheckbox("Use the first check as a baseline", settings.baseline, enabled = !watchingAgain) {
        change(settings.copy(baseline = it))
    }
    WatcherCheckbox("Start a Run on match", settings.run) { change(settings.copy(run = it)) }
    if (settings.run || settings.lookups.isNotBlank()) {
        OutlinedTextField(settings.conversation, {
            change(settings.copy(conversation = it))
        }, readOnly = !creating, label = { Text("Conversation ID") })
    }
    if (settings.run) {
        OutlinedTextField(settings.actions, {
            change(settings.copy(actions = it))
        }, label = { Text("Action functions, comma-separated") })
    }
    OutlinedTextField(settings.lookups, { change(settings.copy(lookups = it)) }, label = { Text("Lookup functions, comma-separated") })
    OutlinedTextField(settings.cooldown, { change(settings.copy(cooldown = it)) }, label = { Text("Cooldown in seconds") })
    OutlinedTextField(settings.cron, { change(settings.copy(cron = it)) }, label = { Text("Calendar schedule (cron)") })
    if (settings.cron.isNotBlank()) OutlinedTextField(settings.zone, { change(settings.copy(zone = it)) }, label = { Text("Time zone") })
    OutlinedTextField(settings.comparison, { change(settings.copy(comparison = it)) }, label = { Text("Exact comparison (optional JSON)") })
    OutlinedTextField(settings.model, { change(settings.copy(model = it)) }, label = { Text("Model (optional)") })
}

@Composable
internal fun WatcherCheckbox(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled, role = Role.Checkbox, onValueChange = change),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label)
    }
}
