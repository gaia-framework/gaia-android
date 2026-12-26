package com.gaiaframework.gaia.feature.code

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeCheck
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.gaia.core.designsystem.GaiaCard

@Composable
internal fun SessionDetail(
    state: CodeState,
    model: CodeViewModel,
) {
    val session = state.detail
    val review = session?.review
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 96.dp),
    ) {
        if (state.viewingNew) {
            item { Targets(state, model) }
        } else if (session != null) {
            summaryActions(state, model, session)
        }
        if (state.showComposer) {
            item { Composer(state, model) }
        }
        if (review != null) {
            if (state.canShowScopes) item { ReviewSelector(state, model) }
            reviewContent(state.diff ?: review)
            if (state.scope == ReviewScope.BRANCH) {
                reviewActions(state, model)
            } else {
                item { Metadata("Switch to Branch to comment or approve the full revision.") }
            }
            sessionHistory(session)
        }
    }
}

private val CodeState.canShowScopes get() = permissions?.reviewScopes == true && detail?.state == "review"

@Composable private fun InterruptedNotice(
    state: CodeState,
    model: CodeViewModel,
) {
    val task = state.detail ?: return
    if (task.state != "blocked") return
    val canInspect = task.review != null || !task.interruptedBase.isNullOrBlank()
    if (!canInspect) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Interrupted task", style = MaterialTheme.typography.titleMedium)
            Metadata(
                if (task.review == null) {
                    "In GAIA Code, inspect the retained files before deciding whether to recover this checkout."
                } else {
                    "Review the saved changes below. Only a paired GAIA Code client can recover this checkout."
                },
            )
        }
        if (state.canPair) PairDevice(model, enabled = !state.locked)
    }
}

private fun LazyListScope.summaryActions(
    state: CodeState,
    model: CodeViewModel,
    session: CodeSession,
) {
    item {
        Summary(session)
        if (session.approval != null) Metadata("Open GAIA Code to review the pending actions.")
        OpenCode(session.id, model.handoffBinding, !state.locked)
    }
    if (session.canInspectCi(state.permissions)) {
        item {
            OutlinedButton({ model.inspectCi(true) }, enabled = !state.locked) { Text("GitHub checks") }
        }
    }
    if (session.state == "blocked") item { InterruptedNotice(state, model) }
    if (session.stoppable) {
        item {
            OutlinedButton(onClick = model::stop, enabled = !state.locked) { Text("Stop task") }
        }
    }
}

private fun LazyListScope.reviewContent(review: CodeReview) {
    if (review.checks.isNotEmpty()) {
        item { Text("Checks", style = MaterialTheme.typography.titleMedium) }
        items(review.checks) { TestResult(it) }
    }
    item {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Changes", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Metadata("Revision ${review.revision.take(12)}")
        }
        if (review.truncated) Text("Showing part of the diff.", color = MaterialTheme.colorScheme.primary)
    }
    if (review.diff.isBlank() && review.files.isEmpty()) item { Metadata("No changes in this scope.") }
    item { ReviewPatch(review) }
}

@Composable
private fun Targets(
    state: CodeState,
    model: CodeViewModel,
) {
    Text("Choose a repository", style = MaterialTheme.typography.titleMedium)
    ModelPicker(state, model)
    Column(Modifier.selectableGroup()) {
        state.permissions?.targets?.forEach { target ->
            val selected = state.targetId == target.id
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = selected,
                        enabled = !state.locked,
                        role = Role.RadioButton,
                        onClick = { model.draft(targetId = target.id) },
                    ).padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected, onClick = null)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(target.name)
                    Metadata("${target.branch} · ${target.host}")
                }
            }
        }
    }
}

@Composable private fun ModelPicker(
    state: CodeState,
    model: CodeViewModel,
) {
    val permissions = state.permissions ?: return
    val selected = state.composerModel ?: "Default"
    val levels = permissions.effortsFor(selected)
    val models = permissions.models.distinct()
    val canChange = models.size > 1 && (state.viewingNew || permissions.turnModels)
    if (!canChange && levels.isEmpty()) {
        Metadata("Model · $selected")
        return
    }
    var open by remember(models, state.locked) { mutableStateOf(false) }
    val current = state.reasoningEffort
    Box {
        OutlinedButton(
            { open = true },
            enabled = !state.locked,
        ) {
            Text("Model · $selected", Modifier.weight(1f, fill = false))
            if (levels.isNotEmpty()) Text(" · ${effortLabel(current)}")
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            if (canChange) {
                models.forEach { candidate ->
                    DropdownMenuItem(
                        text = { Text(candidate) },
                        onClick = {
                            model.draft(chosenModel = candidate.takeUnless { it == state.detail?.model })
                            if (permissions.effortsFor(candidate).isEmpty()) open = false
                        },
                        trailingIcon = { if (candidate == selected) Icon(Icons.Outlined.Check, "Selected") },
                    )
                }
            }
            if (levels.isNotEmpty()) {
                if (canChange) HorizontalDivider()
                Text("Reasoning effort", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
                (listOf(null) + levels).forEach { effort ->
                    DropdownMenuItem(
                        text = { Text(if (effort == null) "Auto · Model default" else effortLabel(effort)) },
                        onClick = {
                            model.chooseReasoning(effort)
                            open = false
                        },
                        trailingIcon = { if (current == effort) Icon(Icons.Outlined.Check, "Selected") },
                    )
                }
            }
        }
    }
}

private fun effortLabel(effort: String?) =
    when (effort) {
        null -> "Auto"
        "xhigh" -> "Extra high"
        else -> effort.replaceFirstChar { it.uppercase() }
    }

@Composable
private fun Composer(
    state: CodeState,
    model: CodeViewModel,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!state.viewingNew &&
            (state.permissions?.canChooseTurnModel == true || state.permissions?.effortsFor(state.composerModel)?.isNotEmpty() == true)
        ) {
            ModelPicker(state, model)
        }
        OutlinedTextField(
            value = state.draft,
            onValueChange = { model.draft(it) },
            label = { Text(if (state.viewingNew) "What should GAIA work on?" else "Follow-up instructions") },
            enabled = !state.locked,
            minLines = if (state.viewingNew) 4 else 1,
            maxLines = 7,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = model::send,
            enabled = !state.locked && state.draft.isNotBlank() && (!state.viewingNew || state.creating),
            modifier = Modifier.align(Alignment.End),
        ) {
            Text(if (state.viewingNew) "Start task" else "Send follow-up")
        }
    }
}

@Composable
private fun Summary(session: CodeSession) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StateLabel(session)
        Text(session.title, style = MaterialTheme.typography.titleLarge)
        Metadata("${session.repository} · ${session.branch} · ${session.host}")
        Metadata(session.model + session.reasoningEffort?.let { " · ${effortLabel(it)} reasoning" }.orEmpty())
        session.message?.takeIf { it.isNotBlank() }?.let { SelectionContainer { Text(it) } }
    }
}

private fun CodeCheck.label(): String =
    when (status) {
        "passed" -> "Passed"
        "failed" -> "Failed"
        else -> "Unknown"
    }

@Composable
private fun TestResult(check: CodeCheck) {
    val output = check.output.orEmpty()
    var expanded by remember(check) { mutableStateOf(check.status == "failed") }
    GaiaCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${check.name} · ${check.label()}",
                Modifier.weight(1f).padding(vertical = 12.dp),
                style = MaterialTheme.typography.labelLarge,
                color = if (check.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            if (output.isNotBlank()) {
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        if (expanded) "Hide test output" else "Show test output",
                    )
                }
            }
        }
        if (expanded && output.isNotBlank()) {
            SelectionContainer {
                Text(
                    output,
                    Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}
