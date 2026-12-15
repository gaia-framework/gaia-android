package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightDelivery
import com.gaiaframework.gaia.core.model.insights.InsightResponse

internal fun LazyListScope.deliverySection(
    entry: Insight,
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    entry.planningNote?.let { note ->
        item {
            SectionTitle("Plan ahead")
            Text(note, style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (entry.delivery != null) item { DeliveryStatus(entry, state, dispatch) }
}

@Composable
private fun DeliveryStatus(
    entry: Insight,
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    val delivery = entry.delivery ?: return
    val respond: (InsightResponse) -> Unit = { dispatch(InsightsAction.ChangeDelivery(entry.id, entry.revision, it)) }
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InsightStatus(entry) { SectionTitle("Delivery") }
            val attempts = if (delivery.attempts == 1) "1 attempt" else "${delivery.attempts} attempts"
            Text(
                "${delivery.stage.deliveryLabel()} · $attempts",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (delivery.acknowledged) Text("You acknowledged this alert.", color = MaterialTheme.colorScheme.primary)
            if (state.canRespond(entry)) {
                DeliveryActions(delivery, !state.busy, respond)
                if (state.canLearnOutcomes) OutcomeMenu(delivery.outcome, !state.busy, respond)
            }
            if (delivery.events.isNotEmpty()) DeliveryTimeline(delivery)
        }
    }
}

@Composable
private fun DeliveryActions(
    delivery: InsightDelivery,
    enabled: Boolean,
    respond: (InsightResponse) -> Unit,
) {
    var confirm by remember(delivery) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 380.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 2 else 1
        FlowRow(
            maxItemsInEachRow = columns,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!delivery.acknowledged) {
                Button({ respond(InsightResponse.Acknowledge) }, Modifier.weight(1f), enabled = enabled) { Text("Acknowledge") }
            }
            if (delivery.protected) {
                OutlinedButton({ respond(InsightResponse.Unprotect) }, Modifier.weight(1f), enabled = enabled) {
                    Text("Remove protection")
                }
            } else if (delivery.canProtect) {
                OutlinedButton({ confirm = true }, Modifier.weight(1f), enabled = enabled) { Text("Always remind me") }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Protect this deadline?") },
            text = {
                Text(
                    "Treat this commitment as critical and request a due alert. Your critical exceptions and limits apply. " +
                        "This won’t enable alerts or create a scheduled task.",
                )
            },
            confirmButton = {
                TextButton({
                    confirm = false
                    respond(InsightResponse.Protect)
                }, enabled = enabled) { Text("Protect deadline") }
            },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DeliveryTimeline(delivery: InsightDelivery) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        onClick = { expanded = !expanded },
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (expanded) "Hide delivery history" else "Delivery history (${delivery.events.size})",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
            )
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
    }
    if (expanded) {
        delivery.events.forEachIndexed { index, event ->
            if (index > 0) HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(event.stage.deliveryLabel(), style = MaterialTheme.typography.titleSmall)
                Text(
                    event.at.readableTime(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (event.detail.isNotBlank()) Text(event.detail, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun String.deliveryLabel() =
    when (this) {
        "created" -> "Notification created"
        "accepted" -> "Push provider accepted"
        "failed" -> "Push failed"
        "unavailable" -> "Push unavailable"
        "suppressed" -> "Push withheld"
        "received" -> "Device received"
        else -> titleCase()
    }

internal fun String.outcomeLabel() = outcomes.entries.firstOrNull { it.key.key == this }?.value

private val outcomes =
    mapOf(
        InsightResponse.Useful to "This was helpful",
        InsightResponse.BadTiming to "Bad timing",
        InsightResponse.PreferPush to "I’d prefer a push notification",
        InsightResponse.PreferVoice to "I’d prefer voice",
        InsightResponse.Accurate to "Accurate",
        InsightResponse.Incorrect to "Incorrect",
        InsightResponse.AlreadyDone to "Already handled",
        InsightResponse.Missed to "GAIA missed something",
    )

@Composable
private fun OutcomeMenu(
    outcome: String?,
    enabled: Boolean,
    respond: (InsightResponse) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val choice = outcome?.outcomeLabel()
    Box {
        TextButton({ expanded = true }, enabled = enabled) {
            Icon(Icons.Outlined.Feedback, null, Modifier.padding(end = 8.dp))
            Text(if (choice == null) "Give feedback" else "Your feedback · $choice")
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            outcomes.forEach { (action, label) ->
                DropdownMenuItem({ Text(label) }, {
                    expanded = false
                    respond(action)
                }, enabled = enabled && action.key != outcome)
            }
            if (outcome != null) {
                HorizontalDivider()
                DropdownMenuItem({ Text("Clear feedback") }, {
                    expanded = false
                    respond(InsightResponse.ClearOutcome)
                }, enabled = enabled)
            }
        }
    }
}
