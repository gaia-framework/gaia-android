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
import com.gaiaframework.gaia.core.model.activity.AssignmentRoutine
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.PlanSource

// Retain form values only in the session ViewModel. Never place titles or inputs in saved instance state.
internal data class RoutineDraft(
    val source: AssignmentRoutine,
    val title: String = source.title,
    val enabled: Boolean = source.enabled,
    val values: Map<String, String> = source.parameters.associate { it.key to it.value.orEmpty() },
) {
    val dirty get() = this != RoutineDraft(source)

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
    if (current) item { SubmitRoutine(state, draft, briefing, planner) }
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
            OutlinedTextField(
                value = draft.values[field.key].orEmpty(),
                onValueChange = { if (it.length <= 160) update(draft.copy(values = draft.values + (field.key to it))) },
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
        StageButton("Stage draft", PlanSource.Routine(draft.source.id, draft.values), state, planner, primary = true)
        Supporting("You can review the draft before starting work.")
    } else {
        Button(
            { planner.change(briefing, draft.editAction()) },
            enabled = state.canAct && draft.dirty && draft.title.trim().length in 1..200,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save new version") }
    }
}
