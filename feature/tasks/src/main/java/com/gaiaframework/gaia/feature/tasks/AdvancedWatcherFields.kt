package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Row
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

    listOf(
        "condition" to "Whenever it matches",
        "transition" to "When it starts matching",
        "new_match" to "New matching items",
    ).forEach { (value, label) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = settings.behavior == value,
                onClick = {
                    change(settings.copy(behavior = value, baseline = watchingAgain || value != "condition"))
                },
            )
            Text(label)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(settings.baseline, { change(settings.copy(baseline = it)) }, enabled = !watchingAgain)
        Text("Use the first check as a baseline")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(settings.run, { change(settings.copy(run = it)) })
        Text("Start a Run on match")
    }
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
