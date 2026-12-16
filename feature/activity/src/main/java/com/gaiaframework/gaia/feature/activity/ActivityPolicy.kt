package com.gaiaframework.gaia.feature.activity

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.model.activity.AssignmentCommand

@Composable
internal fun ActivityPolicy(
    state: ActivityState,
    model: ActivityViewModel,
) {
    val policy = state.capabilities ?: return
    val revision = policy.policyRevision ?: return
    ActivityLimits(policy, state.canAct, model)
    if (policy.mode != "execute") return
    val freeze = !policy.frozen
    val title = if (freeze) "Freeze changes" else "Allow approvals"
    var review by remember(policy.policyRevision) { mutableStateOf(false) }
    if (policy.frozen) Text("Account changes are frozen. Monitoring continues.", color = MaterialTheme.colorScheme.primary)
    TextButton({ review = true }, enabled = state.canAct) { Text(title) }
    if (review) {
        AlertDialog(
            onDismissRequest = { review = false },
            title = { Text("$title for this account?") },
            text = {
                Text(
                    if (freeze) {
                        "Block new approvals and revoke pending reminder and release permissions. Monitoring continues. " +
                            "This cannot undo work that has already started."
                    } else {
                        "You can approve new changes on any device again. Previous permissions stay revoked."
                    },
                )
            },
            confirmButton = {
                Button({
                    review = false
                    model.controls(ActivityControlChange.Freeze(revision, freeze))
                }, enabled = state.canAct) { Text(if (freeze) "Freeze account changes" else "Allow new approvals") }
            },
            dismissButton = { TextButton({ review = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun ApprovalStatus(state: ActivityState) {
    val actions = state.assignment?.actions.orEmpty()
    val approvals = setOf(AssignmentCommand.Approve, AssignmentCommand.Authorize)
    if (actions.any { it in approvals && !state.permits(it) }) {
        Supporting("Approvals are frozen or this action is unavailable. Check Activity for account controls.")
    }
}
