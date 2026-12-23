package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.Assistant
import kotlinx.coroutines.launch
import java.util.UUID

internal fun newTeamRole() = AgentTeamRole("role_" + UUID.randomUUID(), "")

private val invalidName = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}]")

private fun String.validName() = isNotBlank() && length <= 80 && !invalidName.containsMatchIn(this)

private fun AgentTeamPreset.validFor(options: TeamOptions): Boolean =
    name.validName() &&
        templateIssue(options.state.catalog?.limits) == null &&
        roles.size in 1..options.state.roleLimit &&
        roles.all { role ->
            role.name.validName() &&
                role.assistantAvailable(options.assistants) &&
                role.validFallbacks(options)
        }

private fun AgentTeamRole.assistantAvailable(assistants: List<Assistant>) = assistantId == null || assistants.any { it.id == assistantId }

@Composable
internal fun TeamEditor(
    preset: AgentTeamPreset,
    options: TeamOptions,
    dismiss: () -> Unit,
    management: Boolean = false,
    save: (AgentTeamPreset) -> Unit,
) {
    var draft by remember(preset) { mutableStateOf(preset) }
    val title = if (preset.id.isBlank()) "New team" else "Edit team"
    val enabled = options.canChange
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val addRole = remember { BringIntoViewRequester() }
    ExpandedEditorDialog(title, { if (enabled) dismiss() }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = dismiss, enabled = enabled) { Text("Cancel") }
        }
        HorizontalDivider()
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(16.dp)
                .testTag("TeamRoleEditor"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NameField(draft.name, "Team name", enabled) { draft = draft.copy(name = it) }
            Text(
                "Each role can use a saved assistant’s model and instructions. New chats start with fresh worker histories.",
                style = MaterialTheme.typography.bodyMedium,
            )
            TeamRoles(draft, options) { draft = draft.copy(roles = it) }
            OutlinedButton(
                onClick = {
                    draft = draft.copy(roles = draft.roles + newTeamRole())
                    scope.launch {
                        withFrameNanos { }
                        addRole.bringIntoView()
                    }
                },
                enabled = enabled && draft.roles.size < options.state.roleLimit,
                modifier = Modifier.fillMaxWidth().bringIntoViewRequester(addRole),
            ) { Text("Add role") }
            if (draft.roles.size >= options.state.roleLimit) Text("This server allows up to ${options.state.roleLimit} roles.")
            if (options.state.catalog?.supportsCoordination == true) {
                TeamTemplate(draft, options) { draft = it }
            }
        }
        HorizontalDivider()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            options.state.error?.let { PresetError(it) }
            if (enabled) DraftHint(draft)
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled && draft.validFor(options),
                onClick = { save(draft.copy(name = draft.name.trim(), roles = draft.roles.map { it.copy(name = it.name.trim()) })) },
            ) {
                Text(preset.saveLabel(options.state.saving, management))
            }
        }
    }
}

@Composable
private fun DraftHint(draft: AgentTeamPreset) {
    val message =
        when {
            draft.name.isBlank() -> "Enter a team name."
            draft.roles.any { it.name.isBlank() } -> "Name each role before saving or adding template tasks."
            draft.tasks.isNotEmpty() && draft.objective.isNullOrBlank() -> "Add an objective for this plan."
            else -> return
        }
    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun AgentTeamPreset.saveLabel(
    saving: Boolean,
    management: Boolean,
) = when {
    saving -> "Saving…"
    id.isBlank() && !management -> "Save and use team"
    else -> "Save team"
}

@Composable
private fun TeamRoles(
    draft: AgentTeamPreset,
    options: TeamOptions,
    changed: (List<AgentTeamRole>) -> Unit,
) {
    val choices =
        listOf(GaiaChoice("", "Default assistant")) +
            options.assistants.map { GaiaChoice(it.id, it.name, it.model.orEmpty()) }
    draft.roles.forEachIndexed { index, role ->
        key(role.key) {
            val number = index + 1
            val assistant = options.assistants.firstOrNull { it.id == role.assistantId }
            val missing = !role.assistantAvailable(options.assistants)

            fun replace(next: AgentTeamRole) = changed(draft.roles.toMutableList().also { it[index] = next })
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NameField(role.name, "Role $number", options.canChange) { replace(role.copy(name = it)) }
                    GaiaChoicePicker(
                        "Assistant for role $number",
                        if (missing) "Unavailable assistant" else role.assistantId.orEmpty(),
                        choices,
                        options.canChange,
                    ) { replace(role.copy(assistantId = it.ifBlank { null })) }
                    if (missing) PresetError("Choose another assistant or use the default.")
                    assistant?.model?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (options.state.catalog?.supportsProjectCoordination == true) {
                        TeamFallbacks(role, options) { replace(role.copy(fallbackModels = it)) }
                    }
                    if (draft.roles.size > 1) {
                        val removable = draft.tasks.none { it.role == role.key }
                        if (removable) {
                            TextButton(enabled = options.canChange, onClick = { changed(draft.roles - role) }) {
                                Text("Remove role $number", color = MaterialTheme.colorScheme.error)
                            }
                        } else {
                            Text("Reassign this role’s tasks before removing it.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NameField(
    value: String,
    label: String,
    enabled: Boolean,
    change: (String) -> Unit,
) {
    val invalid = value.isNotEmpty() && !value.validName()
    OutlinedTextField(
        value,
        change,
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        isError = invalid,
        supportingText = if (invalid) ({ Text("Use a name of 1–80 characters on one line.") }) else null,
    )
}
