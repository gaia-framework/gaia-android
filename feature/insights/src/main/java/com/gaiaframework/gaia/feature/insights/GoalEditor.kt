package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.GoalStep
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import java.time.ZoneOffset

@Composable
internal fun GoalEditor(
    initial: ContinuityChange.SaveGoal,
    state: InsightsUiState,
    close: () -> Unit,
    save: (ContinuityChange.SaveGoal) -> Unit,
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    val zone = InsightTimeZones.resolve(state.zoneName)
    var time by remember(initial, zone) {
        mutableStateOf(
            initial.targetAt
                ?.instant()
                ?.atZone(zone ?: ZoneOffset.UTC)
                ?.toLocalDateTime(),
        )
    }
    val target = if (zone == null) initial.targetAt else time?.toTarget(zone, initial.targetAt)
    val valid = draft.valid && (time == null || target != null)
    ReviewDialog(
        title = if (draft.id == null) "New goal" else "Edit goal",
        close = close,
        actions = {
            MilestoneWarning(draft)
            TextButton(close) { Text("Cancel") }
            Button({ save(draft.copy(targetAt = target)) }, enabled = !state.busy && valid) { Text("Save goal") }
        },
    ) {
        item {
            Text("Destination · ${state.scopeName}", style = MaterialTheme.typography.labelLarge)
            OutlinedTextField(
                draft.title,
                { draft = draft.copy(title = it) },
                Modifier.fillMaxWidth(),
                label = { Text("Goal title") },
                singleLine = true,
                isError = draft.title.length > 100,
                supportingText = { Text("${draft.title.length} / 100") },
            )
        }
        if (draft.includePlanning) {
            item {
                if (zone != null) {
                    GoalTarget(time, target, zone) { time = it }
                } else {
                    Text("Choose a named time zone or UTC in Insight settings → Schedule to edit the target.")
                }
            }
        }
        item { Text("Add 1–10 milestones. Write a task to check off yourself, or use a tracking line below.") }
        items(draft.steps.size) { index ->
            EditableStep(draft, index) { draft = draft.copy(steps = it) }
        }
        item {
            OutlinedButton(
                { draft = draft.copy(steps = draft.steps + GoalStep("")) },
                enabled = draft.steps.size < 10,
            ) { Text("Add milestone") }
        }
        item { TrackingHelp() }
    }
}

@Composable
private fun MilestoneWarning(draft: ContinuityChange.SaveGoal) {
    if (!draft.hasDuplicateSteps) return
    Text(
        "Give each milestone a different name.",
        Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun EditableStep(
    draft: ContinuityChange.SaveGoal,
    index: Int,
    change: (List<GoalStep>) -> Unit,
) {
    val current = draft.steps[index]
    val update: (GoalStep) -> Unit = { step ->
        change(draft.steps.mapIndexed { i, old -> if (i == index) step else old })
    }
    MilestoneField(
        current,
        index,
        draft.steps.size > 1,
        remove = { change(draft.steps.filterIndexed { i, _ -> i != index }) },
        change = { value -> if (current.label != value) update(GoalStep(value, minutes = current.minutes)) },
    )
    if (draft.includePlanning) MilestoneEstimate(index, current.minutes) { update(current.copy(minutes = it)) }
}

@Composable
private fun MilestoneField(
    step: GoalStep,
    index: Int,
    removable: Boolean,
    remove: () -> Unit,
    change: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = step.label,
            onValueChange = change,
            modifier = Modifier.weight(1f),
            label = { Text("Milestone ${index + 1}") },
            singleLine = true,
            isError = step.label.length > 180,
            supportingText = {
                val mode = if (step.automatic) "Automatic check" else "Manual"
                Text("$mode · ${step.label.length} / 180")
            },
        )
        if (removable) GaiaIconButton("Remove milestone ${index + 1}", Icons.Outlined.Close, remove)
    }
    if (step.label.trim().startsWith("npm ")) {
        Text("This sends the package name and version to the public npm registry.", color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun TrackingHelp() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle("Automatic checks")
        Text(TRACKING_REQUIREMENTS)
        Text("Use these exact formats for steps GAIA verifies.")
        Text("pr owner/repo#123\nrelease owner/repo v1.2.3\nnpm @scope/pkg@1.2.3\nconsumer owner/app @scope/pkg@1.2.3")
        Text("npm checks send package names and versions to the public npm registry. Use only public package details.")
    }
}
