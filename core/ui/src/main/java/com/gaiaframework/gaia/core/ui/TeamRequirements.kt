package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.AgentTeamTaskSpec

private val keyPattern = Regex("[A-Za-z][A-Za-z0-9_-]{0,47}")

internal fun String.isTaskKey() = keyPattern.matches(this)

private fun String.keys() = split(',').map(String::trim).filter(String::isNotBlank)

private fun String.validKeys(limit: Int): Boolean {
    val values = keys()
    return values.size <= limit && values.distinct().size == values.size && values.all { it.isTaskKey() }
}

data class TeamRequirements(
    val findings: String = "",
    val artifacts: String = "",
    val resources: String = "",
    val independent: Boolean = false,
    val attempts: String = "",
    val expectedResult: String = "",
    val requests: String = "",
    val fields: List<TeamResultField> = emptyList(),
    val readResources: String = "",
) {
    fun valid(maxAttempts: Int?) =
        findings.validKeys(4) &&
            artifacts.validKeys(4) &&
            resources.validKeys(8) &&
            readResources.validKeys(8) &&
            !resourceConflict() &&
            validAttempts(maxAttempts) &&
            validRequests() &&
            fields.validSchema()

    fun resourceConflict() = resources.keys().intersect(readResources.keys().toSet()).isNotEmpty()

    fun validRequests() = requests.isEmpty() || (requests.toIntOrNull() ?: 0) in 1..1_000

    fun validAttempts(limit: Int?) = attempts.isEmpty() || (attempts.toIntOrNull() ?: 0) in 1..minOf(limit ?: 64, 64)

    fun applyTo(spec: AgentTeamTaskSpec) =
        spec.copy(
            requiredFindings = findings.keys(),
            requiredArtifacts = artifacts.keys(),
            resources = resources.keys(),
            readResources = readResources.keys(),
            independentReview = independent,
            maxAttempts = attempts.toIntOrNull(),
            expectedResult = expectedResult.takeIf { fields.isEmpty() }?.trim()?.ifEmpty { null },
            resultSchema = fields.toResultSchema(),
            maxRequests = requests.toIntOrNull(),
        )
}

private val strategies =
    listOf(
        GaiaChoice("lead", "Lead managed", "The lead assigns tasks and reviews results."),
        GaiaChoice("hybrid", "Hybrid", "Dispatch ready tasks automatically. Keep decisions explicit."),
        GaiaChoice("automatic", "Automatic", "Dispatch ready tasks and use supported automatic checks."),
        GaiaChoice("supervised", "Human supervised", "You assign tasks and decide whether to accept each result."),
    )

@Composable
fun TeamStrategyPicker(
    value: String?,
    enabled: Boolean,
    change: (String) -> Unit,
) {
    val selected = value ?: "lead"
    GaiaChoicePicker("Execution strategy", selected, strategies, enabled, change)
    val detail = strategies.firstOrNull { it.id == selected }?.detail ?: "This strategy requires a newer client."
    Text(detail, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun TeamRequirementFields(
    draft: TeamRequirements,
    maxAttempts: Int?,
    enabled: Boolean,
    sharedReads: Boolean = false,
    change: (TeamRequirements) -> Unit,
) {
    var expanded by remember { mutableStateOf(draft != TeamRequirements()) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide requirements" else "Evidence and resource requirements")
    }
    if (!expanded) return
    TeamResultEditor(draft, enabled, change)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Separate names with commas. Start each with a letter and use up to 48 letters, digits, hyphens or underscores.",
            style = MaterialTheme.typography.bodySmall,
        )
        KeyField("Required findings", draft.findings, 4, enabled) { change(draft.copy(findings = it)) }
        KeyField("Required artifacts", draft.artifacts, 4, enabled) { change(draft.copy(artifacts = it)) }
        ResourceFields(draft, enabled, sharedReads, change)
        OutlinedTextField(
            draft.attempts,
            { change(draft.copy(attempts = it.take(9))) },
            Modifier.fillMaxWidth(),
            enabled = enabled,
            label = { Text("Attempt limit") },
            singleLine = true,
            isError = !draft.validAttempts(maxAttempts),
            supportingText = { Text(maxAttempts?.let { "Leave empty for the team limit ($it)." } ?: "Leave empty for the team limit.") },
        )
        OutlinedTextField(
            draft.requests,
            { change(draft.copy(requests = it.take(9))) },
            Modifier.fillMaxWidth(),
            enabled = enabled,
            label = { Text("Model request limit") },
            singleLine = true,
            isError = !draft.validRequests(),
            supportingText = { Text("Enter 1–1,000 or leave empty to use the server limit.") },
        )
        TeamToggle("Use a different worker from the prerequisites", draft.independent, enabled) {
            change(draft.copy(independent = it))
        }
    }
}

@Composable
private fun ResourceFields(
    draft: TeamRequirements,
    enabled: Boolean,
    sharedReads: Boolean,
    change: (TeamRequirements) -> Unit,
) {
    KeyField("Exclusive resources", draft.resources, 8, enabled) { change(draft.copy(resources = it)) }
    if (sharedReads || draft.readResources.isNotEmpty()) {
        KeyField("Shared read resources", draft.readResources, 8, enabled) { change(draft.copy(readResources = it)) }
        if (draft.resourceConflict()) {
            Text("Choose either shared or exclusive access for each resource.", color = MaterialTheme.colorScheme.error)
        }
        Text(
            "Readers can share a resource. Exclusive access waits for other users of the same name. GAIA renews locks while tasks run.",
            style = MaterialTheme.typography.bodySmall,
        )
    } else {
        Text("Use the same resource name for tasks that must run separately.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun TeamToggle(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, null, enabled = enabled)
        Text(title)
    }
}

@Composable
private fun KeyField(
    title: String,
    value: String,
    limit: Int,
    enabled: Boolean,
    change: (String) -> Unit,
) {
    val invalid = !value.validKeys(limit)
    OutlinedTextField(
        value,
        { change(it.take(52 * limit)) },
        Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text("$title (up to $limit)") },
        isError = invalid,
        supportingText = if (invalid) ({ Text("Enter up to $limit distinct valid names.") }) else null,
    )
}
