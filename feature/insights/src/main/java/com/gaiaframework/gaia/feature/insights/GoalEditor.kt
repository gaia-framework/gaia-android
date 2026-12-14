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
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
internal fun GoalEditor(
    initial: ContinuityChange.SaveGoal,
    destination: String,
    enabled: Boolean,
    close: () -> Unit,
    save: (ContinuityChange.SaveGoal) -> Unit,
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    ReviewDialog(
        title = if (draft.id == null) "New goal" else "Edit goal",
        close = close,
        actions = {
            TextButton(close) { Text("Cancel") }
            Button({ save(draft) }, enabled = enabled && draft.valid) { Text("Save goal") }
        },
    ) {
        item {
            Text("Destination · $destination", style = MaterialTheme.typography.labelLarge)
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
        item { Text("Add 1–10 milestones. Write a task to check off yourself, or use a tracking line below.") }
        items(draft.steps.size) { index ->
            MilestoneField(
                draft.steps[index],
                index,
                draft.steps.size > 1,
                remove = { draft = draft.copy(steps = draft.steps.filterIndexed { i, _ -> i != index }) },
                change = { value ->
                    val steps = draft.steps.mapIndexed { i, step -> if (i == index && step.label != value) GoalStep(value) else step }
                    draft = draft.copy(steps = steps)
                },
            )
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
