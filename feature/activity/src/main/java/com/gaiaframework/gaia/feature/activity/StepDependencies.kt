package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp

private val prefix = Regex("^after (none|[1-9]\\d?(?:,[1-9]\\d?)*): (\\S.*)$")

internal data class Dependencies(
    val title: String,
    val after: List<Int>?,
) {
    val supportsDependencies: Boolean
        get() {
            val verb = title.substringBefore(' ')
            return verb in checks && verb !in setOf("manual", "wait")
        }

    fun toggle(step: Int): List<Int> {
        val previous = after.orEmpty()
        return if (step in previous) previous - step else (previous + step).sorted()
    }

    fun line(required: List<Int>?): String =
        if (required == null) title else "after ${required.joinToString(",").ifEmpty { "none" }}: $title"
}

internal fun String.dependencies(): Dependencies {
    val match = prefix.matchEntire(this) ?: return Dependencies(this, null)
    return Dependencies(match.groupValues[2], match.groupValues[1].split(',').mapNotNull { it.toIntOrNull() })
}

@Composable
internal fun StepDependencies(
    editor: PlanEditor,
    enabled: Boolean,
    edit: (PlanEditor) -> Unit,
) {
    if (editor.steps.size !in 2..16) return
    if (editor.steps.drop(1).none { it.dependencies().supportsDependencies }) return
    var expanded by remember(editor.planId) { mutableStateOf(false) }
    TextButton({ expanded = !expanded }) { Text(if (expanded) "Hide dependencies" else "Edit dependencies") }
    if (!expanded) return
    ActivityCard {
        Supporting("Choose which earlier steps each check needs. Manual steps, waits and changes always run in order.")
        editor.steps.forEachIndexed { index, line ->
            val step = line.dependencies()
            Text("${index + 1}. ${step.title}")
            if (index > 0 && step.supportsDependencies) {
                DependencyOptions(index, step, enabled) { after ->
                    val lines = editor.steps.toMutableList()
                    lines[index] = step.line(after)
                    edit(editor.copy(lines = lines.joinToString("\n")))
                }
            }
        }
    }
}

@Composable
private fun DependencyOptions(
    index: Int,
    step: Dependencies,
    enabled: Boolean,
    select: (List<Int>?) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(step.after == null, { select(null) }, { Text("In order") }, enabled = enabled)
        FilterChip(step.after == emptyList<Int>(), { select(emptyList()) }, { Text("Independent") }, enabled = enabled)
        for (number in 1..index) {
            FilterChip(
                selected = number in step.after.orEmpty(),
                onClick = { select(step.toggle(number)) },
                label = { Text("After $number") },
                enabled = enabled,
            )
        }
    }
}
