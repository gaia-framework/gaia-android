package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.AssignmentCommand
import com.gaiaframework.gaia.core.model.activity.AssignmentStep
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission

@Composable
internal fun AssignmentScreen(
    state: ActivityState,
    assignment: Assignment,
    model: ActivityViewModel,
    navigate: (String) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ActivityCard { ActivitySummary(assignment.item, state.destinations) } }
        val reviewAction = assignment.nextDecision()
        if (reviewAction != null) {
            item {
                Button(
                    onClick = { model.review(reviewAction) },
                    enabled = state.canAct && state.permits(reviewAction),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(reviewAction.label(assignment.item.status)) }
            }
        }
        assignment.result?.let { result -> item { AssignmentOutcome(result) } }
        if (assignment.canReplan && state.briefing != null) {
            item { FollowUpActions(assignment, state, model.planner) }
        }
        item { PlanAuthority(assignment) }
        item {
            ApprovalStatus(state)
            AssignmentActions(assignment, state, model, reviewAction)
        }
        checks(assignment, !state.stale, navigate) { index ->
            assignment.patchDraft(index, state.capabilities)?.let { draft ->
                TextButton({ model.begin(draft) }, enabled = state.canAct) { Text("Use in new plan") }
            }
        }
        val feedback = assignment.actions.filter { it.feedbackLabel != null }
        if (feedback.isNotEmpty()) {
            item {
                SectionTitle("Feedback")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    feedback.forEach { command ->
                        OutlinedButton({ model.review(command) }, enabled = state.canAct) { Text(command.feedbackLabel.orEmpty()) }
                    }
                }
            }
        }
        changeLog(assignment)
    }
}

private fun LazyListScope.changeLog(assignment: Assignment) {
    if (assignment.events.isEmpty()) return
    item { SectionTitle("Changes") }
    items(assignment.events) { event ->
        ActivityCard {
            Supporting(event.at.localTime())
            Text(event.message)
        }
    }
}

@Composable
private fun PlanAuthority(assignment: Assignment) {
    val permission = DelegatedPermission.entries.find { it.name.lowercase() == assignment.permission }
    ActivityCard {
        if (permission == DelegatedPermission.Release) {
            SectionTitle("Release plan")
            Supporting(assignment.releasePermission())
        } else {
            SectionTitle(permission?.title ?: "Permission unavailable")
            permission?.let { Supporting(it.description) }
        }
        assignment.replaces?.let { Supporting("Starting this replacement stops paused revision ${it.revision}.") }
        if (assignment.objective != assignment.item.title) Text(assignment.objective)
        UsageSummary(assignment)
        Supporting("Revision ${assignment.item.revision} · Expires ${assignment.expiresAt.localTime()}")
    }
}

private fun LazyListScope.checks(
    assignment: Assignment,
    allowPatch: Boolean,
    navigate: ((String) -> Unit)? = null,
    draftPatch: (@Composable (Int) -> Unit)? = null,
) {
    if (assignment.steps.isEmpty()) return
    item { SectionTitle("Steps and evidence") }
    itemsIndexed(assignment.steps) { index, step ->
        ActivityCard {
            StepTitle(step)
            if (allowPatch) {
                step.patch?.let { PatchReview(it) }
                draftPatch?.invoke(index)
            }
            if (step.detail.isNotBlank()) SelectionContainer { Text(step.detail) }
            step.version?.let { Supporting("Published version $it") }
            step.authorizedAt?.let { Supporting("Approved · ${it.localTime()}") }
            ExecutionLink(step, navigate)
            step.verifiedAt?.let {
                val evidence = if (step.status == "confirmed") "Confirmed by you" else "Verified"
                Supporting("$evidence · ${it.localTime()}")
            }
        }
    }
}

@Composable
internal fun StepTitle(step: AssignmentStep) {
    val action = step.kind.actionTitle()
    if (action != null) {
        Text(action, style = MaterialTheme.typography.titleSmall)
        Supporting(step.status.label())
        ReleaseDetails(step.kind, step.line)
    } else {
        Supporting("${step.kind.label()} · ${step.status.label()}")
        Text(step.line, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun ExecutionLink(
    step: AssignmentStep,
    navigate: ((String) -> Unit)?,
) {
    val id = step.executionId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,160}")) } ?: return
    if (step.kind in releaseVerbs && step.status == "verified") {
        SelectionContainer { Text("Verified result · $id", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
    }
    if (navigate == null) return
    when (step.kind) {
        "workflow" -> TextButton({ navigate("workflow-executions/$id") }) { Text("Open workflow execution") }
        "remind" -> TextButton({ navigate("tasks") }) { Text("Open scheduled tasks") }
    }
}

private fun Assignment.nextDecision() = actions.firstOrNull { it == AssignmentCommand.Approve || it == AssignmentCommand.Confirm }

private fun Assignment.labelFor(command: AssignmentCommand) =
    if (command == AssignmentCommand.Authorize && permission == "release") "Review release plan" else command.label(item.status)

@Composable
private fun AssignmentActions(
    assignment: Assignment,
    state: ActivityState,
    model: ActivityViewModel,
    reviewAction: AssignmentCommand?,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (assignment.canStart) {
            Button(onClick = { model.review(null) }, enabled = state.canAct && state.permits(null)) { Text("Review and start") }
        }
        if (state.draft != null && assignment.item.status == "proposed") {
            TextButton(onClick = model::back, enabled = !state.busy) { Text("Edit draft") }
        }
        assignment.actions.filter { it.feedbackLabel == null && it != reviewAction }.forEach { command ->
            OutlinedButton(onClick = { model.review(command) }, enabled = state.canAct && state.permits(command)) {
                Text(assignment.labelFor(command))
            }
        }
        PlanShortcuts(assignment, state, model)
    }
}

@Composable
private fun PlanShortcuts(
    assignment: Assignment,
    state: ActivityState,
    model: ActivityViewModel,
) {
    if (state.canDelegate && assignment.replaceable) {
        TextButton({ model.begin(assignment.revised()) }, enabled = state.canAct) { Text("Revise paused plan") }
    }
    if (state.capabilities?.context == true) {
        if (state.canDelegate) {
            TextButton({ model.context.select() }, enabled = state.canAct) { Text("Use this plan") }
        }
        TextButton(onClick = model::handoff, enabled = state.canAct) { Text("Continue on another device") }
    }
}

@Composable
internal fun DecisionScreen(
    state: ActivityState,
    review: Review,
    model: ActivityViewModel,
) {
    val snapshot = review.snapshot
    val release = snapshot.permission == "release" && review.command == AssignmentCommand.Authorize
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            if (release) {
                SectionTitle("Authorize this release plan?")
                Text(
                    "GAIA can make each change once without asking again. A release may become public immediately. " +
                        "Pause or freeze changes to require approval for remaining actions.",
                )
            } else {
                SectionTitle(review.command.question(snapshot.item.status))
                Text(review.command.explanation())
            }
        }
        item {
            ActivityCard {
                Text(snapshot.item.title, style = MaterialTheme.typography.titleMedium)
                Supporting(state.destinations.description(snapshot.item.scope))
                SelectionContainer {
                    Text(
                        snapshot.item.detail,
                        fontFamily = if (review.command == AssignmentCommand.Approve) FontFamily.Monospace else null,
                    )
                }
            }
        }
        item { PlanAuthority(snapshot) }
        checks(snapshot, !state.stale)
        item {
            ApprovalStatus(state)
            Button(
                onClick = { model.decide(review) },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.canAct && review.snapshot == state.assignment && state.permits(review.command),
            ) { Text(if (release) "Authorize this release plan" else review.command.confirmation(snapshot.item.status)) }
            TextButton(model::back, modifier = Modifier.fillMaxWidth(), enabled = !state.busy) { Text("Go back") }
        }
    }
}

private val commandLabels =
    mapOf(
        AssignmentCommand.Check to "Check again",
        AssignmentCommand.Audit to "Start daily checks",
        AssignmentCommand.Acknowledge to "Acknowledge reminder",
        AssignmentCommand.Confirm to "Confirm step",
        AssignmentCommand.Approve to "Review change",
        AssignmentCommand.Reject to "Decline change",
        AssignmentCommand.Authorize to "Review reminder",
    )

private fun AssignmentCommand.label(status: String) =
    if (this == AssignmentCommand.Stop && status == "completed") "Stop follow-up checks" else commandLabels[this] ?: name

private fun AssignmentCommand?.question(status: String) =
    when (this) {
        null -> "Start this plan?"
        AssignmentCommand.Audit -> "Recheck this outcome daily?"
        AssignmentCommand.Stop -> if (status == "completed") "Stop checking this outcome?" else "Stop future work?"
        else -> label(status) + "?"
    }

private fun AssignmentCommand?.confirmation(status: String) =
    when (this) {
        null -> "Start assignment"
        AssignmentCommand.Approve -> "Approve this change"
        AssignmentCommand.Authorize -> "Authorize one reminder"
        AssignmentCommand.Confirm -> "I completed this step"
        else -> label(status)
    }

private val explanations =
    mapOf(
        AssignmentCommand.Pause to "Pause future checks. Any reminder or release permission will need your approval again.",
        AssignmentCommand.Resume to "Resume checking this plan without restoring paused permissions.",
        AssignmentCommand.Check to "Ask GAIA to check the current evidence again.",
        AssignmentCommand.Acknowledge to "Record that you saw the delivered reminder. This does not send another reminder.",
        AssignmentCommand.Audit to "Recheck this outcome daily until the plan expires. Read-only checks cannot repeat a change.",
        AssignmentCommand.Stop to "Stop future work. Completed actions and actions already under way cannot be undone here.",
        AssignmentCommand.Confirm to "Record your confirmation of the current manual step. This is not independent verification.",
        AssignmentCommand.Approve to "Check the target and proposed action. Approval applies only to this revision.",
        AssignmentCommand.Reject to "Decline the pending change for this revision.",
        AssignmentCommand.Authorize to
            "GAIA can schedule this reminder without asking again, immediately if there are no pending steps. " +
            "Authorization ends at the listed expiry, or if you pause this plan or freeze changes.",
    )

private fun AssignmentCommand?.explanation(): String =
    if (this == null) {
        "GAIA can continue in the background under the permission below until the plan ends."
    } else {
        explanations.getValue(this)
    }
