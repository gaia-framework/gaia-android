package com.gaiaframework.gaia.feature.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
private fun ScopePicker(
    state: MemoryUiState,
    label: String,
    select: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier =
                Modifier.semantics {
                    contentDescription =
                        "Memory scope"
                },
            enabled = !state.learningBusy,
        ) {
            Text(label, modifier = Modifier.weight(1f, fill = false))
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Personal") }, onClick = {
                select(null)
                expanded =
                    false
            })
            state.organizeProjects.forEach { project ->
                DropdownMenuItem(text = { Text(project.name) }, onClick = {
                    select(project.id)
                    expanded =
                        false
                })
            }
        }
    }
}

@Composable
private fun OrganizeMemories(
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
) {
    Text(
        "Choose which conversations GAIA should process next.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    var scope by rememberSaveable {
        mutableStateOf<String?>(
            null,
        )
    }
    var receiptScope by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = state.organizeProjects.firstOrNull { it.id == scope }
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ScopePicker(state, selected?.name ?: "Personal") { scope = it }
        FilledTonalButton(
            onClick = {
                receiptScope = scope
                onAction(MemoryAction.Organize(selected?.id))
            },
            enabled = !state.learningBusy,
        ) { Text("Organize now") }
    }
    if (receiptScope == scope && !state.learningBusy) {
        state.organizeStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun ChatPreferences(
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
) {
    Text("Chat preferences", style = MaterialTheme.typography.titleMedium)
    state.freshDefault?.let { fresh ->
        PreferenceSwitch(
            "Start new chats Fresh by default",
            "Fresh chats don’t use or add memories. Existing chats keep their setting.",
            fresh,
            !state.learningBusy,
        ) {
            onAction(MemoryAction.SetChatDefault(it))
        }
    }
    state.learning?.let { pref ->
        PreferenceSwitch(
            "Learn from future conversations",
            "Learn from regular text and voice chats. Fresh chats are excluded.",
            pref.enabled,
            !state.learningBusy && (pref.available || pref.enabled),
        ) {
            onAction(MemoryAction.SetLearning(it))
        }
    }
}

@Composable
private fun ReviewLearnedButton(
    reviewing: Boolean,
    enabled: Boolean,
    onReview: (Boolean) -> Unit,
) {
    TextButton(onClick = {
        onReview(!reviewing)
    }, enabled = enabled) {
        Text(if (reviewing) "Hide learned memories" else "Review learned memories")
        Icon(if (reviewing) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, contentDescription = null)
    }
}

@Composable
internal fun MemoryPreferences(
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
    reviewing: Boolean,
    onReview: (Boolean) -> Unit,
) {
    Column(Modifier.padding(horizontal = 20.dp)) {
        ChatPreferences(state, onAction)
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
        Text("Learned memories", modifier = Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
        if (state.learning?.let { it.enabled && it.available } == true) {
            OrganizeMemories(state, onAction)
        }
        ReviewLearnedButton(reviewing, !state.learningBusy, onReview)
        val noLearned = state.learned.isEmpty() && !state.learningBusy && state.learningError == null
        if (reviewing && noLearned) {
            Text("No learned memories yet.", style = MaterialTheme.typography.bodySmall)
        }
        state.learningError?.let { Text(it) }
    }
}

@Composable
private fun PreferenceSwitch(
    label: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = change,
            ).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.Switch(checked = checked, enabled = enabled, onCheckedChange = null)
    }
}
