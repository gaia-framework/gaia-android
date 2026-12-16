package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.AssignmentAlerts
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.insights.InsightScope

@Composable
fun AssignmentDelivery(
    model: ActivityViewModel,
    scope: InsightScope,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(model, scope, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.planner.delivery(scope) }
    }
    state.briefing?.takeIf { it.scope == scope }?.let { AlertOptions(it, state.canAct, model.planner) }
    if (state.filter == scope) {
        state.issue?.let { Supporting(it.explanation()) }
        state.notice?.let { Supporting(it) }
        if (!state.busy && state.briefing == null && state.notice != null) {
            TextButton({ model.planner.delivery(scope) }) { Text("Retry assignment settings") }
        }
    }
}

@Composable
internal fun AlertOptions(
    briefing: ActivityBriefing,
    enabled: Boolean,
    planner: ActivityPlanner,
) {
    SectionTitle("Assignment alerts")
    if (briefing.scope.assistantId != null) {
        Supporting("Inbox only. Assignments for a named assistant cannot send device alerts or spoken briefings.")
        return
    }
    Supporting("Important covers decisions, failures and uncertain results. All also includes completed assignments.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssignmentAlerts.entries.forEach { option ->
            FilterChip(
                selected = option == briefing.alerts,
                enabled = enabled,
                onClick = { planner.change(briefing, BriefingAction.Settings(option, briefing.learning)) },
                label = { Text(if (option == AssignmentAlerts.Inbox) "Inbox only" else option.name) },
            )
        }
    }
    Supporting("Device alerts require push notifications in Insights. Quiet hours and destination preferences apply.")
    if (briefing.scope.projectId != null) {
        Supporting("Allow the relevant source and project alerts in Insights. Spoken briefings are only available for Personal.")
    } else {
        Supporting("To hear updates during eligible Personal calls, turn on Voice offers and spoken briefings in Insights.")
    }
}

@Composable
internal fun LearningSwitch(
    briefing: ActivityBriefing,
    enabled: Boolean,
    planner: ActivityPlanner,
) {
    var confirm by remember(briefing.revision) { mutableStateOf(false) }

    fun set(value: Boolean) = planner.change(briefing, BriefingAction.Settings(briefing.alerts, value))
    Row(
        Modifier.fillMaxWidth().toggleable(briefing.learning, enabled, Role.Switch) {
            if (it) set(true) else confirm = true
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Learn from assignment outcomes", Modifier.weight(1f))
        Switch(briefing.learning, onCheckedChange = null, enabled = enabled)
    }
    Supporting("Use future outcomes here to suggest reusable routines. Saved routines never carry permission to act.")
    if (confirm) {
        ConfirmPlanningAction(
            "Turn off learning?",
            "This erases lessons and suggestions for this destination. Saved routines stay available.",
            "Turn off learning",
            { confirm = false },
        ) { set(false) }
    }
}

@Composable
internal fun ConfirmPlanningAction(
    heading: String,
    message: String,
    confirmLabel: String,
    dismiss: () -> Unit,
    accept: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(heading) },
        text = { Text(message) },
        confirmButton = {
            TextButton({
                dismiss()
                accept()
            }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}
