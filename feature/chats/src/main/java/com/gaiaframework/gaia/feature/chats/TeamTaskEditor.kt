package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamTask
import com.gaiaframework.gaia.core.model.AgentTeamTaskSpec
import com.gaiaframework.gaia.core.ui.ExpandedEditorDialog
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.TeamRequirementFields
import com.gaiaframework.gaia.core.ui.TeamRequirements
import com.gaiaframework.gaia.core.ui.toResultFields
import java.util.UUID

internal fun AgentTeam.roleName(task: AgentTeamTask) = roles.firstOrNull { it.key == task.role }?.name ?: task.role

internal fun AgentTeam.availablePrerequisites(editing: String?): List<AgentTeamTask> {
    val excluded = mutableSetOf<String>()
    if (editing != null) {
        excluded.add(editing)
        do {
            val previous = excluded.size
            tasks.filter { it.dependsOn.any(excluded::contains) }.forEach { excluded.add(it.key) }
        } while (previous != excluded.size)
    }
    return tasks.filterNot { it.key in excluded || it.state in setOf("abandoned", "cancelled") }
}

internal fun AgentTeam.dependencyLimit(editing: String?): Int {
    val used = tasks.filterNot { it.key == editing }.sumOf { it.dependsOn.size }
    return ((limits?.maxDependencies ?: Int.MAX_VALUE) - used).coerceIn(0, 64)
}

private val AgentTeam.hasRoleSpace get() = !strictRoles && roles.size < minOf(64, limits?.maxTasks ?: 64)

internal data class TaskDraft(
    val role: String,
    val fresh: Boolean,
    val instructions: String,
    val acceptance: String,
    val dependencies: List<String>,
    val messages: Boolean,
    val requirements: TeamRequirements = TeamRequirements(),
    val editing: String? = null,
) {
    fun validFor(board: AgentTeam) =
        instructions.isNotBlank() &&
            acceptance.isNotBlank() &&
            board.roles.any { it.key == role } &&
            requirements.valid(board.limits?.maxAttempts) &&
            !conflictsWith(board)

    fun conflictsWith(board: AgentTeam) =
        !fresh &&
            board.tasks.any {
                val predecessor = requirements.independent && it.key in dependencies
                val dependent = it.independentReview && editing != null && editing in it.dependsOn
                (predecessor || dependent) && it.role == role
            }

    fun change(
        board: AgentTeam,
        previous: AgentTeamTask?,
    ): TeamChange.FollowUp {
        val source = board.roles.first { it.key == role }
        val newRole =
            if (fresh && board.hasRoleSpace) {
                AgentTeamRole("manual_" + UUID.randomUUID(), source.name, source.assistantId)
            } else {
                null
            }
        val key = previous?.key ?: generateSequence(1) { it + 1 }.map { "followUp$it" }.first { id -> board.tasks.none { it.key == id } }
        val spec =
            AgentTeamTaskSpec(
                key,
                newRole?.key ?: role,
                instructions.trim(),
                acceptance.trim(),
                dependencies,
                messages && board.limits?.messaging == true,
            )
        return TeamChange.FollowUp(board.revision, requirements.applyTo(spec), newRole)
    }
}

internal fun AgentTeam.draft(task: AgentTeamTask?) =
    TaskDraft(
        task?.role ?: roles.firstOrNull()?.key.orEmpty(),
        task == null && hasRoleSpace,
        task?.instructions.orEmpty(),
        task?.acceptance.orEmpty(),
        task?.dependsOn.orEmpty(),
        task?.allowMessages == true,
        TeamRequirements(
            task?.requiredFindings.orEmpty().joinToString(),
            task?.requiredArtifacts.orEmpty().joinToString(),
            task?.resources.orEmpty().joinToString(),
            task?.independentReview == true,
            task?.maxAttempts?.toString().orEmpty(),
            task?.expectedResult.orEmpty(),
            task?.maxRequests?.toString().orEmpty(),
            task?.resultSchema.toResultFields(),
            task?.readResources.orEmpty().joinToString(),
        ),
        editing = task?.key,
    )

@Composable
internal fun TeamFollowUp(
    board: AgentTeam,
    submit: (TeamChange) -> Unit,
) {
    if (board.tasks.size >= (board.limits?.maxTasks ?: 64)) return
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Add follow-up") }
    if (open) {
        TeamTaskEditor(board, null, { open = false }) {
            open = false
            submit(it)
        }
    }
}

@Composable
internal fun TeamTaskEditor(
    board: AgentTeam,
    task: AgentTeamTask?,
    dismiss: () -> Unit,
    submit: (TeamChange) -> Unit,
) {
    val snapshot = remember { board }
    var draft by remember { mutableStateOf(snapshot.draft(task)) }
    val candidates = remember { snapshot.availablePrerequisites(task?.key) }
    val title = if (task == null) "Add follow-up" else "Edit task ${task.key}"
    ExpandedEditorDialog(title, dismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = dismiss) { Text("Cancel") }
        }
        HorizontalDivider()
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .testTag("TaskEditor"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RolePicker(snapshot, draft.role, { draft = draft.copy(role = it) }, draft.fresh) { draft = draft.copy(fresh = it) }
            TeamField(draft.instructions, "Instructions") { draft = draft.copy(instructions = it.take(12_000)) }
            TeamField(draft.acceptance, "Acceptance criteria") { draft = draft.copy(acceptance = it.take(2_000)) }
            Dependencies(snapshot, task, candidates, draft.dependencies) { draft = draft.copy(dependencies = it) }
            if (snapshot.strategy != null) {
                TeamRequirementFields(draft.requirements, snapshot.limits?.maxAttempts, true, (snapshot.coordinationVersion ?: 0) >= 2) {
                    draft = draft.copy(requirements = it)
                }
                if (draft.conflictsWith(snapshot)) {
                    Text("An independent review and its prerequisites must use different roles.", color = MaterialTheme.colorScheme.error)
                }
            }
            if (snapshot.limits?.messaging == true) {
                TeamCheck("Allow peer messages", draft.messages) { draft = draft.copy(messages = it) }
                Text(
                    "Both tasks must be active and allow messages. Notes never grant permissions or approve tools.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        HorizontalDivider()
        val current = snapshot.revision == board.revision
        if (!current) Text("The plan changed. Close this editor to review it.", color = MaterialTheme.colorScheme.error)
        Button(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            enabled = current && draft.validFor(snapshot),
            onClick = { submit(draft.change(snapshot, task)) },
        ) { Text(if (task == null) "Add to plan" else "Save task") }
    }
}

@Composable
private fun RolePicker(
    board: AgentTeam,
    role: String,
    onRole: (String) -> Unit,
    fresh: Boolean,
    onFresh: (Boolean) -> Unit,
) {
    val choices =
        board.roles.map { role ->
            val bound = if (role.subagentId == null) "Unassigned" else "Retained worker"
            val tasks = board.tasks.filter { it.role == role.key }.joinToString(", ") { it.key }
            GaiaChoice(role.key, role.name, if (tasks.isEmpty()) bound else "$bound · $tasks")
        }
    GaiaChoicePicker("Role", role, choices, onSelect = onRole)
    if (board.hasRoleSpace) {
        TeamCheck("Use a fresh worker", fresh, onChange = onFresh)
        Text(
            if (fresh) {
                "Start with a clean history and the same assistant. Useful for an independent review."
            } else {
                "Keep this role’s worker and its previous assignment history."
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Dependencies(
    board: AgentTeam,
    editing: AgentTeamTask?,
    candidates: List<AgentTeamTask>,
    selected: List<String>,
    onChange: (List<String>) -> Unit,
) {
    val limit = board.dependencyLimit(editing?.key)
    Text("Depends on", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    Text(
        "Work waits until every selection is accepted. ${selected.size} of $limit prerequisites selected.",
        style = MaterialTheme.typography.bodySmall,
    )
    val selectedOnly = board.tasks.filter { it.key in selected && it !in candidates }
    (candidates + selectedOnly).forEach { prerequisite ->
        val id = prerequisite.key
        val checked = id in selected
        TeamCheck(
            "$id · ${board.roleName(prerequisite)} · ${prerequisite.state.label()}",
            checked,
            checked || selected.size < limit,
        ) { onChange(if (it) selected + id else selected - id) }
    }
}

@Composable
internal fun TeamCheck(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(selected, enabled, Role.Checkbox, onValueChange = onChange).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(selected, null, enabled = enabled)
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
