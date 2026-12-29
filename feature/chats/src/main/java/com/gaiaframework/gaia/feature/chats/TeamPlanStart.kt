package com.gaiaframework.gaia.feature.chats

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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.ui.ExpandedEditorDialog
import com.gaiaframework.gaia.core.ui.TeamRequirementFields
import com.gaiaframework.gaia.core.ui.TeamRequirements
import com.gaiaframework.gaia.core.ui.TeamStrategyPicker

private const val START_PLAN_LABEL = "Start a plan"

@Composable
internal fun TeamPlanStart(
    catalog: AgentTeamCatalog,
    submit: (TeamChange.Start) -> Unit,
) {
    if (!catalog.enabled || (catalog.limits?.maxTasks ?: 1) < 1) {
        Text("New plans are unavailable on this server.")
        return
    }
    var open by remember { mutableStateOf(false) }
    Text("No plan yet. Let the lead decide how to proceed, or add the first task yourself.")
    Button(onClick = { open = true }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) { Text(START_PLAN_LABEL) }
    if (open) {
        FirstTask(catalog, { open = false }) {
            open = false
            submit(it)
        }
    }
}

@Composable
private fun FirstTask(
    catalog: AgentTeamCatalog,
    dismiss: () -> Unit,
    submit: (TeamChange.Start) -> Unit,
) {
    val messaging = catalog.limits?.messaging ?: catalog.messaging
    var draft by remember { mutableStateOf(PlanDraft()) }
    var strategy by remember { mutableStateOf<String?>(null) }
    var requirements by remember { mutableStateOf(TeamRequirements()) }
    ExpandedEditorDialog(START_PLAN_LABEL, dismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(START_PLAN_LABEL, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = dismiss) { Text("Cancel") }
        }
        HorizontalDivider()
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TeamField(draft.objective, "Plan objective") { draft = draft.copy(objective = it.take(2_000)) }
            Text("First task", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text("Start with a fresh worker. You can add more tasks and dependencies after creating the plan.")
            TeamField(draft.role, "Role name") { draft = draft.copy(role = it.take(80)) }
            TeamField(draft.instructions, "Instructions") { draft = draft.copy(instructions = it.take(12_000)) }
            TeamField(draft.criteria, "Acceptance criteria") { draft = draft.copy(criteria = it.take(2_000)) }
            if (catalog.supportsCoordination) {
                TeamStrategyPicker(strategy, true) { strategy = it }
                TeamRequirementFields(requirements, catalog.limits?.maxAttempts, true, catalog.supportsProjectCoordination) {
                    requirements = it
                }
            }
            if (messaging) {
                TeamCheck("Allow peer messages", draft.messages) { draft = draft.copy(messages = it) }
                Text("Both tasks must be active and allow messages.", style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider()
        Button(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            enabled = draft.complete && requirements.valid(catalog.limits?.maxAttempts),
            onClick = {
                val start = draft.start(messaging)
                submit(start.copy(task = requirements.applyTo(start.task), strategy = strategy))
            },
        ) { Text("Create plan") }
    }
}
