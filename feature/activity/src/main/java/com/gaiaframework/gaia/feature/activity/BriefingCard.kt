package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.ActivityItem
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.BriefingItem

@Composable
internal fun BriefingCard(
    briefing: ActivityBriefing,
    state: ActivityState,
    model: ActivityViewModel,
    navigate: (String) -> Unit,
) {
    var expanded by remember(briefing.scope) { mutableStateOf(false) }
    ActivityCard {
        SectionTitle("Since last check")
        BriefingSummary(briefing, state.destinations.description(briefing.scope))
        briefing.items.forEach { row ->
            HorizontalDivider()
            BriefingRow(row, expanded, state.canAct) { openSource(row.item, model, navigate) }
        }
        if (briefing.partial.isNotEmpty()) {
            val missing = briefing.partial.joinToString { it.label() }
            Supporting("Unavailable sources · $missing. Refresh to review the complete briefing.")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (briefing.items.isNotEmpty()) {
                TextButton({ expanded = !expanded }) { Text(if (expanded) "Show less" else "Show details") }
            }
            if (briefing.partial.isEmpty()) {
                TextButton({ model.planner.change(briefing, BriefingAction.Seen) }, enabled = state.canAct) {
                    Text("Mark reviewed")
                }
            }
        }
        PlanningLinks(briefing, state, model.planner)
    }
}

@Composable
private fun BriefingSummary(
    briefing: ActivityBriefing,
    destination: String,
) {
    val since = briefing.since?.let { "Reviewed ${it.localTime()}" } ?: "First briefing"
    Supporting("$destination · $since")
    if (briefing.total > briefing.items.size) Supporting("Top ${briefing.items.size} of ${briefing.total} updates")
    if (briefing.items.isEmpty()) Supporting("No updates from available sources.")
}

@Composable
private fun BriefingRow(
    row: BriefingItem,
    expanded: Boolean,
    enabled: Boolean,
    onOpen: () -> Unit,
) {
    val item = row.item
    val canOpen = item.source == "delegation" || item.route != null
    val target =
        if (canOpen) {
            Modifier.clickable(enabled = enabled, onClickLabel = "Open ${item.title}", role = Role.Button, onClick = onOpen)
        } else {
            Modifier
        }
    Row(target.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val priority = if (item.needsYou) "Needs you · " else ""
            val source = if (item.source == "delegation") "Assignment" else item.source.label()
            Text("$priority$source · ${item.status.label()}", style = MaterialTheme.typography.labelLarge)
            Text(
                item.title,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
            )
            Supporting(row.reason)
            if (expanded) {
                if (item.detail.isNotBlank()) Text(item.detail)
                Supporting(item.updatedAt.localTime())
            }
        }
        if (canOpen) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
    }
}

private fun openSource(
    item: ActivityItem,
    model: ActivityViewModel,
    navigate: (String) -> Unit,
) {
    if (item.source == "delegation") model.open(item.sourceId) else item.route?.let(navigate)
}

@Composable
private fun PlanningLinks(
    briefing: ActivityBriefing,
    state: ActivityState,
    planner: ActivityPlanner,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.canDelegate || briefing.plan != null) {
            Button({ planner.open(PlanningPanel.Plan) }, enabled = state.canAct) {
                Text(if (briefing.plan == null) "Plan next steps" else "Review staged plan")
            }
        }
        OutlinedButton({ planner.open(PlanningPanel.Objectives) }, enabled = state.canAct) { Text("Objectives") }
        OutlinedButton({ planner.open(PlanningPanel.Routines) }, enabled = state.canAct) { Text("Routines & learning") }
        TextButton({ planner.open(PlanningPanel.Alerts) }, enabled = state.canAct) { Text("Assignment alerts") }
    }
}
