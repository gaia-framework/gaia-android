package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.model.activity.DelegationCapabilities
import com.gaiaframework.gaia.core.model.insights.InsightScope

@Composable
internal fun DraftScreen(
    state: ActivityState,
    draft: Draft,
    model: ActivityViewModel,
    scroll: LazyListState,
) {
    val capabilities = state.capabilities
    if (capabilities == null) {
        Supporting("Could not load permissions. Refresh Activity to continue editing your draft.")
        return
    }
    val invalid = draft.validation(capabilities.maxSteps)
    if (draft.scope == InsightScope()) AppointmentDialog(model.appointments, draft)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = scroll,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Destination(state, draft, model) }
        item {
            OutlinedTextField(
                value = draft.objective,
                onValueChange = { model.edit(draft.copy(objective = it)) },
                label = { Text("What should GAIA accomplish?") },
                minLines = 2,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item { PermissionOptions(state, draft, model) }
        item {
            OutlinedTextField(
                value = draft.checks,
                onValueChange = { model.edit(draft.copy(checks = it)) },
                label = { Text("Steps · one per line") },
                minLines = 3,
                enabled = !state.busy,
                isError = invalid != null,
                supportingText = { Text(invalid ?: "${draft.steps.size} of ${capabilities.maxSteps} steps") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (capabilities.offersPatchPR(draft)) {
                PatchPullRequest(draft, !state.busy, model::edit)
            }
            if (draft.permission != DelegatedPermission.Selected) {
                ReleaseComposer(draft, capabilities, !state.busy, model::edit)
            }
            StepHelp(draft, capabilities)
            StepTools(state, draft, model, capabilities)
        }
        item { ChangeBudget(draft, !state.busy, model::edit) }
        item { Expiration(state, draft, model) }
        item {
            Supporting("GAIA will show you the proposed plan before starting work.")
            Button(
                onClick = model::propose,
                enabled = !state.busy && draft.objective.isNotBlank() && invalid == null && draft.permission in capabilities.permissions,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Preview plan") }
        }
    }
}

@Composable
private fun StepTools(
    state: ActivityState,
    draft: Draft,
    model: ActivityViewModel,
    capabilities: DelegationCapabilities,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (draft.scope == InsightScope() && draft.permission != DelegatedPermission.Release) {
            val available = !state.busy && draft.steps.size < capabilities.maxSteps
            val focus = LocalFocusManager.current
            val keyboard = LocalSoftwareKeyboardController.current
            TextButton({
                focus.clearFocus()
                keyboard?.hide()
                model.appointments.open()
            }, enabled = available) { Text("Add appointment") }
        }
        if (capabilities.context) GitHubPicker(state, model)
    }
}

@Composable
private fun GitHubPicker(
    state: ActivityState,
    model: ActivityViewModel,
) {
    var show by remember { mutableStateOf(false) }
    TextButton({ show = true }, enabled = !state.busy) { Text("Add GitHub link") }
    if (show || state.shared != null) {
        LinkPicker(state.shared, {
            show = false
            model.context.clear()
        }) {
            show = false
            model.context.clear()
            model.context.select(it)
        }
    }
}

internal fun Draft.validation(max: Int): String? =
    when {
        !validBudget() -> "Set a change limit from 0 to 16."
        objective.trim().length > 500 -> "Limit the objective to 500 characters."
        steps.size > max -> "Use up to $max steps."
        steps.any { it.length > 512 } -> "Limit each step to 512 characters."
        steps.distinct().size < steps.size -> "Remove duplicate steps."
        permission == DelegatedPermission.Selected && !selectedReminder() ->
            "Finish this plan with exactly one personal reminder."
        else -> null
    }

private fun Draft.validBudget() = proposalLimit?.let { it in 0..16 } ?: true

private fun Draft.selectedReminder() =
    steps.isNotEmpty() && steps.last().startsWith("remind ") && steps.dropLast(1).none { it.startsWith("remind ") }

@Composable
private fun Destination(
    state: ActivityState,
    draft: Draft,
    model: ActivityViewModel,
) {
    var choose by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf(false) }
    val goals = state.destinations.goals
    SectionTitle("Destination")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ choose = true }, enabled = !state.busy && draft.replaces == null) {
            Text(state.destinations.description(draft.scope))
        }
        if (draft.goalId != null) {
            TextButton({ model.edit(draft.copy(goalId = null)) }, enabled = !state.busy) { Text("Unlink goal") }
        } else if (goals.isNotEmpty()) {
            TextButton({ link = true }, enabled = !state.busy) { Text("Use existing goal") }
        }
    }
    DestinationHelp(state, draft)
    if (choose) {
        DestinationPicker(state, false, { choose = false }) { scope ->
            choose = false
            if (scope != null && scope != draft.scope) model.edit(Draft(scope, days = draft.days))
        }
    }
    if (link) {
        AlertDialog(
            onDismissRequest = { link = false },
            title = { Text("Start from a goal") },
            text = {
                LazyColumn {
                    item { Supporting("Replace the objective and steps with the remaining work on this goal.") }
                    items(goals) { goal ->
                        TextButton({
                            link = false
                            model.edit(draft.link(goal))
                        }) { Text(goal.title) }
                    }
                }
            },
            confirmButton = { TextButton({ link = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DestinationHelp(
    state: ActivityState,
    draft: Draft,
) {
    if (draft.replaces != null) Supporting("The new plan replaces your paused plan only after confirmation.")
    state.destinations.goals
        .find { it.id == draft.goalId }
        ?.let { Supporting("Linked goal · ${it.title}") }
    if (state.destinations.incomplete) Supporting("Some destinations or goals are unavailable.")
}

@Composable
internal fun DestinationPicker(
    state: ActivityState,
    filter: Boolean,
    dismiss: () -> Unit,
    select: (InsightScope?) -> Unit,
) {
    val options = state.destinations
    val targets = state.targets(filter)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Destination") },
        text = {
            LazyColumn {
                if (filter) item { TextButton({ select(null) }) { Text("All destinations") } }
                if (!filter && state.draft?.objective?.isNotBlank() == true) {
                    item { Supporting("Changing destination clears this draft to keep contexts separate.") }
                }
                items(targets.entries.toList()) { (scope, name) ->
                    TextButton({ select(scope) }) { Text(name) }
                }
                if (options.loading) item { Supporting("Loading destinations…") }
                if (options.incomplete) item { Supporting("Some destinations may be unavailable.") }
            }
        },
        confirmButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}

private fun ActivityState.targets(filter: Boolean) =
    buildMap {
        put(InsightScope(), "Personal")
        destinations.projects.forEach { (id, name) -> put(InsightScope(projectId = id), "Project · $name") }
        destinations.assistants.forEach { (id, name) -> put(InsightScope(assistantId = id), "Assistant · $name") }
        if (filter) page?.items?.forEach { putIfAbsent(it.scope, destinations.description(it.scope)) }
    }

@Composable
private fun PermissionOptions(
    state: ActivityState,
    draft: Draft,
    model: ActivityViewModel,
) {
    SectionTitle("What GAIA can do")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val options = state.capabilities?.permissions.orEmpty()
        val personal = draft.scope == InsightScope() && draft.replaces == null
        options
            .filter {
                when (it) {
                    DelegatedPermission.Selected -> personal
                    DelegatedPermission.Release -> draft.replaces == null
                    else -> true
                }
            }.forEach { permission ->
                FilterChip(
                    selected = permission == draft.permission,
                    onClick = { model.edit(draft.copy(permission = permission)) },
                    enabled = !state.busy,
                    label = { Text(permission.title) },
                )
            }
    }
    Supporting(draft.permission.description)
}

internal val DelegatedPermission.title: String
    get() =
        when (this) {
            DelegatedPermission.Track -> "Track only"
            DelegatedPermission.Prepare -> "Prepare"
            DelegatedPermission.Review -> "Ask first"
            DelegatedPermission.Selected -> "One reminder"
            DelegatedPermission.Release -> "Authorize this release plan"
        }

internal val DelegatedPermission.description: String
    get() =
        when (this) {
            DelegatedPermission.Track -> "Check progress without making changes."
            DelegatedPermission.Prepare -> "Check progress and prepare a private report or checklist."
            DelegatedPermission.Review -> "Request approval for each proposed change before running it."
            DelegatedPermission.Release -> "After review, GAIA can run each listed GitHub action once when its checks pass."
            DelegatedPermission.Selected -> "Schedule a personal reminder when ready. Pause or freeze to require approval again."
        }

private val changePermissions = setOf(DelegatedPermission.Release, DelegatedPermission.Review)

private fun DelegationCapabilities.offersPatchPR(draft: Draft) =
    canApprove("draft-pr") && maxSteps >= 2 && draft.permission in changePermissions

@Composable
private fun StepHelp(
    draft: Draft,
    capabilities: DelegationCapabilities,
) {
    var help by remember { mutableStateOf(false) }
    if (draft.permission == DelegatedPermission.Selected) {
        Supporting("Finish with remind <ISO time> <message>. No other actions are allowed.")
    } else if (draft.permission == DelegatedPermission.Release) {
        Supporting("Include at least one GitHub action. Use automatic checks only. Pause or freeze to revoke permission.")
    } else {
        Supporting("Use a manual step you can confirm or add an automatic check.")
    }
    if (draft.permission !in setOf(DelegatedPermission.Track, DelegatedPermission.Selected)) {
        DependencyHelp(capabilities.resolverAvailable)
    }
    if (draft.permission in changePermissions) {
        ReleaseHelp(capabilities)
    }
    TextButton({ help = !help }) { Text(if (help) "Hide examples" else "Show step examples") }
    if (help) {
        ActivityCard {
            Text("Automatic checks", style = MaterialTheme.typography.titleSmall)
            Text("pr org/repo#42\nrelease org/repo v1.2.3\nnpm @org/name@1.2.3\nconsumer org/app @org/name@1.2.3")
            Supporting("Check the downloaded package against a trusted SHA-512 integrity value")
            Text("artifact @org/name@1.2.3 sha512-<full base64 digest>")
            Supporting("Wait until a specific time in UTC")
            Text("wait 2027-01-15T14:00:00Z")
            Text("workspace <run UUID>\nchecks org/repo#42 <head SHA> Build\nasset org/repo v1.2.3 app.zip\nlock org/app @org/name@1.2.3")
            ReleaseExamples()
            if (draft.permission == DelegatedPermission.Review) ApprovalHelp(draft.scope, capabilities)
        }
    }
}

@Composable
private fun ReleaseExamples() {
    Supporting("Start a check independently or wait for earlier step numbers")
    Text("after none: npm @org/name@1.2.3\nafter 1,2: release org/repo v1.2.3")
    Supporting("Pin GitHub checks to full 40-character commit IDs")
    Text("ready org/repo#42 HEAD_SHA BASE_SHA\nmerged org/repo#42 HEAD_SHA main MERGE_SHA")
    Text("sync org/repo SHA develop\npublished org/repo v1.2.3 SHA")
    Text("build org/app SHA Test\ndependency org/app SHA packages/app @org/name@1.2.3")
}

@Composable
private fun ApprovalHelp(
    scope: InsightScope,
    capabilities: DelegationCapabilities,
) {
    Supporting("Changes require separate approval")
    if (capabilities.canApprove("workflow") && scope.assistantId == null) Text("workflow <published workflow UUID>")
    if (capabilities.canApprove("remind") && scope == InsightScope()) Text("remind <ISO time> <message>")
}

@Composable
private fun Expiration(
    state: ActivityState,
    draft: Draft,
    model: ActivityViewModel,
) {
    SectionTitle("Expires after")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        mapOf(null to "Server default", 1 to "1 day", 7 to "1 week", 30 to "30 days").forEach { (days, title) ->
            FilterChip(
                selected = draft.days == days,
                onClick = { model.edit(draft.copy(days = days)) },
                enabled = !state.busy,
                label = { Text(title) },
            )
        }
    }
}
