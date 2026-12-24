package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.AgentTeamLimits
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.AgentTeamTaskSpec

internal fun AgentTeamPreset.templateIssue(limits: AgentTeamLimits?): String? =
    when {
        shareKnowledge && projectId == null -> "Sharing findings requires a project."
        tasks.isEmpty() -> null
        objective.isNullOrBlank() -> "Enter an objective for this task plan."
        !fits(limits) -> "This plan exceeds the team task or dependency limit."
        else -> roleIssue()
    }

private fun AgentTeamPreset.roleIssue(): String? =
    when {
        tasks.any { task -> roles.none { it.key == task.role } } -> "Choose an available role for every task."
        tasks.any { task -> task.independentReview && hasSharedRole(task) } ->
            "Independent reviews must use a different role from their prerequisites."
        else -> null
    }

private fun AgentTeamPreset.fits(limits: AgentTeamLimits?): Boolean =
    tasks.size <= (limits?.maxTasks ?: 64) && tasks.sumOf { it.dependsOn.size } <= (limits?.maxDependencies ?: Int.MAX_VALUE)

private fun AgentTeamPreset.hasSharedRole(task: AgentTeamTaskSpec) = tasks.any { it.key in task.dependsOn && it.role == task.role }

internal fun AgentTeamPreset.dependencyIssue(
    edited: AgentTeamTaskSpec,
    limits: AgentTeamLimits?,
): String? {
    val others = tasks.filterNot { it.key == edited.key }
    val links = others.sumOf { it.dependsOn.size } + edited.dependsOn.size
    return when {
        limits != null && links > limits.maxDependencies -> "The plan allows up to ${limits.maxDependencies} dependencies."
        edited.independentReview && hasSharedRole(edited) -> "Choose a different role from the prerequisites for independent review."
        others.any { it.independentReview && edited.key in it.dependsOn && it.role == edited.role } ->
            "A dependent review uses this role. Choose a different role."
        else -> null
    }
}

internal fun List<AgentTeamTaskSpec>.allowedSources(key: String): List<AgentTeamTaskSpec> {
    val unavailable = mutableSetOf(key)
    do {
        val count = unavailable.size
        filter { it.dependsOn.any(unavailable::contains) }.forEach { unavailable.add(it.key) }
    } while (unavailable.size > count)
    return filterNot { it.key in unavailable }
}

@Composable
internal fun TeamTemplate(
    draft: AgentTeamPreset,
    options: TeamOptions,
    update: (AgentTeamPreset) -> Unit,
) {
    var index by remember { mutableStateOf<Int?>(null) }
    HorizontalDivider()
    Text("Execution", style = MaterialTheme.typography.titleMedium)
    TeamStrategyPicker(draft.strategy, options.canChange) { update(draft.copy(strategy = it)) }
    TeamToggle("Only use the saved roles", draft.strictRoles, options.canChange) { update(draft.copy(strictRoles = it)) }
    ProjectPolicy(draft, options, update)
    Text("Reusable plan", style = MaterialTheme.typography.titleMedium)
    Text("Leave the plan empty for the lead to design each time.", style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(
        draft.objective.orEmpty(),
        { update(draft.copy(objective = it.take(2_000).takeUnless(String::isBlank))) },
        Modifier.fillMaxWidth(),
        enabled = options.canChange,
        label = { Text("Objective") },
    )
    draft.tasks.forEachIndexed { i, task ->
        TemplateRow(draft, task, options.canChange, { index = i }) {
            update(draft.copy(tasks = draft.tasks - task))
        }
    }
    draft.templateIssue(options.state.catalog?.limits)?.let { PresetError(it) }
    OutlinedButton(
        onClick = { index = draft.tasks.size },
        enabled = options.canChange && draft.tasks.size < options.state.roleLimit && draft.roles.all { it.name.isNotBlank() },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Add template task") }
    index?.let { i ->
        TaskEditor(draft, i, options, { index = null }) { task ->
            val tasks = draft.tasks.toMutableList()
            if (i == tasks.size) tasks.add(task) else tasks[i] = task
            update(draft.copy(tasks = tasks))
            index = null
        }
    }
}

@Composable
private fun ProjectPolicy(
    draft: AgentTeamPreset,
    options: TeamOptions,
    update: (AgentTeamPreset) -> Unit,
) {
    if (options.projectId != null) {
        TeamToggle("Limit this team to this project", draft.projectId != null, options.canChange) {
            update(draft.copy(projectId = if (it) options.projectId else null, shareKnowledge = it && draft.shareKnowledge))
        }
    } else if (draft.projectId != null) {
        Text("Only available in its project.", style = MaterialTheme.typography.bodySmall)
    }
    if (options.state.catalog?.supportsProjectCoordination == true) {
        if (draft.projectId != null) {
            TeamToggle("Reuse project knowledge", draft.shareKnowledge, options.canChange) { update(draft.copy(shareKnowledge = it)) }
            Text(
                "Share accepted findings and linked artifact text from successful runs with future runs of this team in this project.",
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            val hint = if (options.projectId == null) "Open this team in a project chat" else "Limit this team to the project"
            Text("$hint to enable shared knowledge.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TemplateRow(
    draft: AgentTeamPreset,
    task: AgentTeamTaskSpec,
    enabled: Boolean,
    edit: () -> Unit,
    remove: () -> Unit,
) {
    val locked = draft.tasks.any { task.key in it.dependsOn }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            val role = draft.roles.firstOrNull { it.key == task.role }?.name ?: "Missing role"
            Text("${task.key} · $role", style = MaterialTheme.typography.titleSmall)
            Text(task.instructions, maxLines = 3)
            TemplateRequirements(task)
            if (task.dependsOn.isNotEmpty()) Text("After ${task.dependsOn.joinToString()}", style = MaterialTheme.typography.labelLarge)
            Row {
                TextButton(enabled = enabled, onClick = edit) { Text("Edit task") }
                TextButton(enabled = enabled && !locked, onClick = remove) { Text("Remove") }
            }
            if (locked) Text("Remove dependencies before deleting this task.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TemplateRequirements(task: AgentTeamTaskSpec) {
    val items =
        buildList {
            if (task.independentReview) add("Independent review")
            if (task.allowMessages) add("Peer messages")
            if (task.requiredFindings.isNotEmpty()) add("Findings · ${task.requiredFindings.joinToString()}")
            if (task.requiredArtifacts.isNotEmpty()) add("Artifacts · ${task.requiredArtifacts.joinToString()}")
            if (task.resources.isNotEmpty()) add("Exclusive · ${task.resources.joinToString()}")
            if (task.readResources.isNotEmpty()) add("Shared read · ${task.readResources.joinToString()}")
        }
    if (items.isNotEmpty()) Text(items.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
}

private fun AgentTeamTaskSpec.requirements() =
    TeamRequirements(
        requiredFindings.joinToString(),
        requiredArtifacts.joinToString(),
        resources.joinToString(),
        independentReview,
        maxAttempts?.toString().orEmpty(),
        expectedResult.orEmpty(),
        maxRequests?.toString().orEmpty(),
        resultSchema.toResultFields(),
        readResources.joinToString(),
    )

private fun AgentTeamPreset.validKey(
    key: String,
    original: AgentTeamTaskSpec?,
) = key.isTaskKey() && (original != null || tasks.none { it.key == key })

private fun AgentTeamTaskSpec.isSpecified() = instructions.isNotBlank() && acceptance.isNotBlank()

@Composable
private fun TaskEditor(
    draft: AgentTeamPreset,
    index: Int,
    options: TeamOptions,
    close: () -> Unit,
    save: (AgentTeamTaskSpec) -> Unit,
) {
    val original = draft.tasks.getOrNull(index)
    val catalog = options.state.catalog
    val limits = catalog?.limits
    var task by remember { mutableStateOf(original ?: AgentTeamTaskSpec("", draft.roles.first().key, "", "", emptyList())) }
    var requirements by remember { mutableStateOf(task.requirements()) }
    val keyValid = draft.validKey(task.key, original)
    val problem = draft.dependencyIssue(task.copy(independentReview = requirements.independent), limits)
    val complete = keyValid && task.isSpecified() && requirements.valid(limits?.maxAttempts)
    ExpandedEditorDialog("Template task", close) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Template task", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = close) { Text("Cancel") }
        }
        HorizontalDivider()
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                task.key,
                { task = task.copy(key = it.take(48)) },
                Modifier.fillMaxWidth(),
                label = { Text("Task key") },
                singleLine = true,
                enabled = original == null,
                isError = task.key.isNotEmpty() && !keyValid,
                supportingText = { Text("Use a unique name such as review_tests. Start with a letter and avoid spaces.") },
            )
            GaiaChoicePicker("Role", task.role, draft.roles.map { GaiaChoice(it.key, it.name) }) { task = task.copy(role = it) }
            OutlinedTextField(
                task.instructions,
                { task = task.copy(instructions = it.take(12_000)) },
                Modifier.fillMaxWidth(),
                label = { Text("Instructions") },
            )
            OutlinedTextField(
                task.acceptance,
                { task = task.copy(acceptance = it.take(2_000)) },
                Modifier.fillMaxWidth(),
                label = { Text("Acceptance criteria") },
            )
            TemplateLinks(draft, task, original?.key) { task = task.copy(dependsOn = it) }
            if (catalog?.messaging == true) {
                TeamToggle("Allow peer messages", task.allowMessages, true) { task = task.copy(allowMessages = it) }
            }
            TeamRequirementFields(requirements, limits?.maxAttempts, true, catalog?.supportsProjectCoordination == true) {
                requirements = it
            }
        }
        problem?.let { PresetError(it) }
        Button(
            onClick = { save(requirements.applyTo(task)) },
            enabled = complete && problem == null,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        ) { Text("Keep task") }
    }
}

@Composable
private fun TemplateLinks(
    draft: AgentTeamPreset,
    task: AgentTeamTaskSpec,
    originalKey: String?,
    change: (List<String>) -> Unit,
) {
    val sources = draft.tasks.allowedSources(originalKey.orEmpty())
    if (sources.isNotEmpty()) Text("Depends on", style = MaterialTheme.typography.titleSmall)
    sources.forEach { source ->
        TeamToggle(source.key, source.key in task.dependsOn, true) {
            change(if (it) task.dependsOn + source.key else task.dependsOn - source.key)
        }
    }
}
