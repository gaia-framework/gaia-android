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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard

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
                    contentDescription = "Memory scope"
                    stateDescription = label
                },
            enabled = state.canManageLearning,
        ) {
            Text(label, modifier = Modifier.weight(1f, fill = false))
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Personal") }, onClick = {
                select(null)
                expanded = false
            })
            state.organizeProjects.forEach { project ->
                DropdownMenuItem(text = { Text(project.name) }, onClick = {
                    select(project.id)
                    expanded = false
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
        "Prioritize pending memories from personal chats or a project.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    var scope by rememberSaveable { mutableStateOf<String?>(null) }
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
            enabled = state.canManageLearning,
        ) { Text("Organize now") }
    }
    if (receiptScope == scope && !state.learningBusy) {
        state.organizeStatus?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

private fun learningDescription(
    available: Boolean,
    paused: Boolean,
): String =
    when {
        !available -> "Background learning is unavailable on this server."
        paused -> "Learning is paused while conversation history is off."
        else -> "Learn from regular text and voice chats. Fresh chats are excluded."
    }

@Composable
private fun ChatPreferences(
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
) {
    state.freshDefault?.let { fresh ->
        PreferenceSwitch(
            "Start new chats Fresh by default",
            "Fresh chats don’t use or add memories. Existing chats keep their setting.",
            fresh,
            state.canManageLearning,
        ) {
            onAction(MemoryAction.SetChatDefault(it))
        }
    }
    if (state.freshDefault != null && state.learning != null) HorizontalDivider()
    state.learning?.let { pref ->
        PreferenceSwitch(
            "Learn from future conversations",
            learningDescription(pref.available, state.historyOff && pref.enabled),
            pref.enabled,
            state.canManageLearning && (pref.available || pref.enabled),
        ) {
            onAction(MemoryAction.SetLearning(it))
        }
    }
}

@Composable
private fun RecallPreference(
    state: MemoryUiState,
    onAction: (MemoryAction) -> Unit,
) {
    state.recall?.let { recall ->
        HorizontalDivider()
        PreferenceSwitch(
            "Reference conversation history",
            if (recall.available) {
                "Turn off to hide learned memories and pause learning. Saved memories stay available."
            } else {
                "Conversation history is unavailable on this server."
            },
            recall.enabled && recall.available,
            recall.available && state.canManageLearning,
        ) { onAction(MemoryAction.SetRecall(it)) }
    }
    state.recallError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun ReviewLearnedButton(
    reviewing: Boolean,
    enabled: Boolean,
    onReview: (Boolean) -> Unit,
) {
    OutlinedButton(
        onClick = { onReview(!reviewing) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    ) {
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
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Chat preferences", modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        GaiaCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                ChatPreferences(state, onAction)
                RecallPreference(state, onAction)
            }
        }
        Text(
            "Learned memories",
            modifier = Modifier.padding(top = 12.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        if (state.canOrganize) {
            OrganizeMemories(state, onAction)
        }
        ReviewLearnedButton(reviewing, state.canManageLearning && !state.historyOff, onReview)
        LearningStatus(state, reviewing)
    }
}

@Composable
private fun LearningStatus(
    state: MemoryUiState,
    reviewing: Boolean,
) {
    val noLearned = state.learned.isEmpty() && !state.learningBusy && state.learningError == null
    if (state.historyOff) {
        Text(
            "Turn on Reference conversation history to use learned memories.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    } else if (reviewing && noLearned) {
        Text("No learned memories yet.", style = MaterialTheme.typography.bodySmall)
    }
    if (state.learningBusy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
    state.learningError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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
