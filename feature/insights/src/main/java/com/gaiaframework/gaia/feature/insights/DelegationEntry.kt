package com.gaiaframework.gaia.feature.insights

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightGoal
import com.gaiaframework.gaia.core.model.insights.InsightScope

class DelegationEntry(
    val scope: InsightScope,
    val objective: String,
    val steps: List<String>,
    val goalId: String? = null,
)

val LocalDelegate = staticCompositionLocalOf<((DelegationEntry) -> Unit)?> { null }
val LocalAssignmentDelivery = staticCompositionLocalOf<@Composable (InsightScope) -> Unit> { {} }

@Composable
internal fun DelegateGoal(
    goal: InsightGoal,
    state: InsightsUiState,
) {
    val delegate = LocalDelegate.current ?: return
    if (goal.state != "active") return
    val remaining = goal.steps.filterNot { it.done }.map { it.label }
    if (remaining.isEmpty()) return
    OutlinedButton(
        onClick = { delegate(DelegationEntry(state.scope, goal.title, remaining, goal.id)) },
        enabled = !state.busy,
    ) { Text("Delegate goal") }
}

@Composable
internal fun DelegateMeeting(entry: Insight) {
    val delegate = LocalDelegate.current ?: return
    if (entry.kind != "meeting" || entry.state != "active" || entry.classification != "verified") return
    if (entry.projectId != null || entry.assistantId != null) return
    val label = "appointment ${entry.id} ${entry.revision} ${entry.expiresAt}"
    val request = DelegationEntry(InsightScope(), "Verify my meeting time", listOf(label))
    OutlinedButton({ delegate(request) }) { Text("Delegate meeting checks") }
}
