package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.model.activity.DelegationMetrics

@Composable
internal fun ChangeBudget(
    draft: Draft,
    enabled: Boolean,
    edit: (Draft) -> Unit,
) {
    if (draft.permission in setOf(DelegatedPermission.Track, DelegatedPermission.Prepare)) return
    OutlinedTextField(
        value = draft.changeLimit?.toString().orEmpty(),
        onValueChange = { value ->
            if (value.length <= 2 && value.all { it in '0'..'9' }) {
                edit(draft.copy(changeLimit = value.toIntOrNull()))
            }
        },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        label = { Text("Change limit for this plan") },
        placeholder = { Text("Planned changes only") },
        modifier = Modifier.fillMaxWidth(),
        isError = draft.changeLimit != null && draft.changeLimit !in 0..16,
        supportingText = {
            Text("Optional · 0–16 changes in total. Further changes pause at this limit. Daily limits still apply.")
        },
    )
}

@Composable
internal fun UsageSummary(assignment: Assignment) {
    val limit = assignment.item.changeLimit ?: return
    val changes = assignment.steps.count { it.kind in releaseVerbs || it.kind == "workflow" || it.kind == "remind" }
    val usage = "${assignment.item.changesUsed ?: 0} of $limit changes used"
    Supporting(if (changes > limit) "$usage · Further changes pause at this limit." else usage)
}

@Composable
internal fun ActivityMetrics(metrics: DelegationMetrics) {
    SectionTitle("Account activity")
    with(metrics) {
        Text("$completed completed · $failed failed · $uncertain uncertain")
        Supporting("Check uncertain outcomes before repeating a change.")
        val wait = if (pendingNotifications > 0) " · Oldest waiting ${oldestPendingSeconds}s" else ""
        Text("$pendingNotifications notifications waiting$wait")
        Supporting("$retries retries · $duplicateChangesBlocked duplicate changes prevented")
    }
}
