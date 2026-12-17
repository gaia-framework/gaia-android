package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.DelegationCapabilities

@Composable
internal fun ActivityLimits(
    policy: DelegationCapabilities,
    state: ActivityState,
    model: ActivityViewModel,
) {
    val enabled = state.canAct
    val revision = policy.policyRevision ?: return
    val maximum = policy.dailyChangeLimit?.takeIf { policy.mode == "execute" }
    if (maximum == null && policy.contextAvailable != true && policy.metrics == null) return
    var open by remember(revision) { mutableStateOf(false) }
    TextButton({ open = true }, enabled = enabled) { Text("Activity controls") }
    if (!open) return

    fun plan() {
        open = false
        model.planner.open(PlanningPanel.Options)
    }
    val planning = if (state.briefing?.planning == null) null else ::plan
    LimitsDialog(policy, enabled, planning, { open = false }) { value, allow ->
        open = false
        model.controls(ActivityControlChange.Limits(revision, value, allow))
    }
}

@Composable
private fun LimitsDialog(
    policy: DelegationCapabilities,
    enabled: Boolean,
    planning: (() -> Unit)?,
    dismiss: () -> Unit,
    save: (Int?, Boolean?) -> Unit,
) {
    val maximum = policy.dailyChangeLimit.takeIf { policy.mode == "execute" }
    var limit by remember { mutableStateOf(policy.ownerDailyLimit?.toString().orEmpty()) }
    var allow by remember { mutableStateOf(policy.contextAllowed) }
    val invalid = invalidLimit(maximum, limit)
    val changed = policy.limitsChanged(limit, allow)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Activity controls") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (maximum != null) {
                    Supporting("${policy.dailyChangesUsed ?: 0} changes used today. Resets at midnight UTC.")
                    LimitField(limit, maximum, invalid) { limit = it }
                }
                if (policy.contextAvailable == true && policy.contextAllowed != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Selected context and handoffs", Modifier.weight(1f))
                        Switch(
                            checked = allow == true,
                            onCheckedChange = { allow = it },
                            modifier = Modifier.semantics { contentDescription = "Selected context and handoffs" },
                        )
                    }
                    Supporting("Allow one-time links and continue on another signed-in device.")
                }
                Supporting("Saving changes cancels pending reminder and release permissions.")
                if (planning != null) {
                    PlanningShortcut(planning, enabled, changed)
                }
                policy.metrics?.let { ActivityMetrics(it) }
            }
        },
        confirmButton = {
            Button({ save(limit.toIntOrNull(), allow) }, enabled = enabled && changed && !invalid) { Text("Save controls") }
        },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PlanningShortcut(
    open: () -> Unit,
    enabled: Boolean,
    changed: Boolean,
) {
    TextButton(onClick = open, enabled = enabled && !changed) { Text("Planning preferences") }
}

private fun DelegationCapabilities.limitsChanged(
    limit: String,
    allow: Boolean?,
) = limit.toIntOrNull() != ownerDailyLimit || allow != contextAllowed

private fun invalidLimit(
    maximum: Int?,
    limit: String,
): Boolean = maximum != null && limit.isNotEmpty() && limit.toIntOrNull() !in 0..maximum

@Composable
private fun LimitField(
    limit: String,
    maximum: Int,
    invalid: Boolean,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        limit,
        onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) change(it) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Daily change limit") },
        placeholder = { Text("Server limit · $maximum") },
        isError = invalid,
        supportingText = { Text("Use 0 to $maximum. Clear to follow the server limit.") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
    )
}
