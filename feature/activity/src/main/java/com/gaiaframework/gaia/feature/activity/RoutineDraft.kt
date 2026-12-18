package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.AdviceSource
import com.gaiaframework.gaia.core.model.activity.AssignmentRoutine
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.PlanSource
import java.time.LocalDate
import java.time.format.DateTimeParseException

// Retain form values only in the session ViewModel. Never place titles or inputs in saved instance state.
internal data class RoutineDraft(
    val source: AssignmentRoutine,
    val title: String = source.title,
    val enabled: Boolean = source.enabled,
    val values: Map<String, String> = source.parameters.associate { it.key to it.value.orEmpty() },
) {
    val dirty get() = this != RoutineDraft(source)

    val errors =
        source.parameters
            .mapNotNull { field -> routineInputError(field.kind, values[field.key].orEmpty())?.let { field.key to it } }
            .toMap()

    fun matches(latest: List<AssignmentRoutine>) = latest.any { it.id == source.id && it.version == source.version }

    fun editAction() =
        BriefingAction.EditRoutine(
            source.id,
            requireNotNull(source.version),
            title.trim(),
            values.filterValues { it.isNotBlank() },
            enabled,
        )
}

private const val HOUR_MINUTE = "(?:[01][0-9]|2[0-3]):[0-5][0-9]"
private val routineTime = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}T$HOUR_MINUTE:[0-5][0-9](?:[.][0-9]+)?(?:Z|[+-]$HOUR_MINUTE)")
private val lineBreak = Regex("[\\n\\r\\u2028\\u2029]")
private val repositoryName = Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")

internal fun routineInputError(
    kind: String,
    input: String,
): String? {
    val value = input.trim()
    return when {
        value.isEmpty() -> null
        value.length > 160 -> "Use 160 characters or fewer."
        lineBreak.containsMatchIn(value) -> "Enter a single line."
        kind == "date" && !validTime(value) -> "Use a valid date with seconds and an offset, for example 2028-02-29T10:30:00Z."
        kind == "repository" && !validRepository(value) -> "Enter a repository as owner/name."
        else -> null
    }
}

private fun validRepository(value: String) = repositoryName.matches(value) && ".." !in value

private fun validTime(value: String): Boolean =
    try {
        routineTime.matches(value) && LocalDate.parse(value.take(10)).toString() == value.take(10)
    } catch (_: DateTimeParseException) {
        false
    }

internal fun LazyListScope.routineForm(
    briefing: ActivityBriefing,
    state: ActivityState,
    planner: ActivityPlanner,
) {
    val draft = state.editor.routine ?: return
    val use = state.panel == PlanningPanel.UseRoutine
    val current = draft.matches(briefing.routines)
    val enabled = current && state.canEditPlan

    fun update(next: RoutineDraft) = planner.edit(state.editor.copy(routine = next))
    item {
        SectionTitle("${draft.source.title} · Version ${draft.source.version}")
        if (!current) Supporting("The routine changed or was removed. Go back to review the latest version. Your edits haven’t been saved.")
    }
    if (!use) {
        item {
            OutlinedTextField(
                draft.title,
                { update(draft.copy(title = it)) },
                label = { Text("Routine name") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                isError = draft.title.trim().length !in 1..200,
                supportingText = {
                    if (draft.title.isBlank()) Text("Enter a name.")
                    if (draft.title.trim().length > 200) Text("Use 200 characters or fewer.")
                },
            )
            Choice("Available to use", draft.enabled, enabled) { update(draft.copy(enabled = it)) }
        }
    }
    inputFields(draft, enabled, use, ::update)
    if (current) {
        item { AdviceButton(state, planner, AdviceSource.Routine(draft.source.id)) }
        item { SubmitRoutine(state, draft, briefing, planner) }
    }
}

private fun LazyListScope.inputFields(
    draft: RoutineDraft,
    enabled: Boolean,
    use: Boolean,
    update: (RoutineDraft) -> Unit,
) {
    if (draft.source.parameters.isNotEmpty()) {
        item {
            Supporting(
                if (use) {
                    "Changes apply to this draft only. Leave a field blank to review that step manually. Never enter credentials."
                } else {
                    "Optional defaults for future drafts. Leave blank to ask each time. Never enter credentials."
                },
            )
        }
        items(draft.source.parameters, key = { it.key }) { field ->
            val error = draft.errors[field.key]
            OutlinedTextField(
                value = draft.values[field.key].orEmpty(),
                onValueChange = { update(draft.copy(values = draft.values + (field.key to it))) },
                isError = error != null,
                supportingText = error?.let { message -> { Text(message) } },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(field.label) },
            )
        }
        if (!use) {
            item {
                TextButton({ update(draft.copy(values = draft.values.mapValues { "" })) }, enabled = enabled) { Text("Clear defaults") }
            }
        }
    }
}

@Composable
private fun SubmitRoutine(
    state: ActivityState,
    draft: RoutineDraft,
    briefing: ActivityBriefing,
    planner: ActivityPlanner,
) {
    if (state.panel == PlanningPanel.UseRoutine) {
        StageButton(
            "Stage draft",
            PlanSource.Routine(draft.source.id, draft.values),
            state,
            planner,
            primary = true,
        )
        Supporting("You can review the draft before starting work.")
    } else {
        Button(
            { planner.change(briefing, draft.editAction()) },
            enabled = state.canAct && draft.dirty && draft.errors.isEmpty() && draft.title.trim().length in 1..200,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save new version") }
    }
}
