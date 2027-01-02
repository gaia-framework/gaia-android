package com.gaiaframework.gaia.feature.code.session

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CHAT_TARGET
import com.gaiaframework.code.CodeCheck
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.matchingModels
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.ui.codeTaskText
import com.gaiaframework.gaia.feature.code.CodeState
import com.gaiaframework.gaia.feature.code.CodeViewModel
import com.gaiaframework.gaia.feature.code.Metadata
import com.gaiaframework.gaia.feature.code.chooseReasoning
import com.gaiaframework.gaia.feature.code.connection.OpenCode
import com.gaiaframework.gaia.feature.code.connection.PairDevice
import com.gaiaframework.gaia.feature.code.review.ReviewPatch
import com.gaiaframework.gaia.feature.code.review.ReviewSelector
import com.gaiaframework.gaia.feature.code.review.reviewActions

@Composable
internal fun SessionDetail(
    state: CodeState,
    model: CodeViewModel,
) {
    val session = state.detail
    val review = session?.review
    val list = rememberLazyListState()
    val focus = remember(session?.id) { FocusRequester() }
    var showHistory by rememberSaveable(session?.id) { mutableStateOf(false) }
    LazyColumn(
        state = list,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 32.dp),
    ) {
        if (state.viewingNew) {
            item { WorkspaceChoice(state, model) }
        } else if (session != null) {
            summaryActions(state, model, session)
            failureDetails(state, model, list, focus)
        }
        if (state.showComposer) {
            item { Composer(state, model, focus) }
        }
        if (review != null) {
            if (state.canShowScopes) item { ReviewSelector(state, model) }
            reviewContent(state.diff ?: review)
            if (state.scope == ReviewScope.BRANCH) {
                reviewActions(state, model)
            } else {
                item { Metadata("Switch to Branch to comment or approve the full revision.") }
            }
        }
        state.historySession?.let { sessionHistory(it, showHistory) { showHistory = !showHistory } }
    }
}

internal val CodeState.canShowScopes get() = permissions?.reviewScopes == true && detail?.state == "review"

private val CodeState.historySession get() = detail?.takeIf { permissions?.canReview == true }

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
        FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OpenCode(session.id, model.handoffBinding, !state.locked, state.canPair, state.permissions?.webOrigin)
            if (session.canInspectCi(state.permissions)) {
                OutlinedButton({ model.inspectCi(true) }, enabled = !state.locked) { Text("GitHub checks") }
            }
            if (session.stoppable) {
                OutlinedButton(
                    onClick = model::stop,
                    enabled = !state.locked,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Stop task") }
            }
        }
    }
    if (state.canAttach) item { WorkspaceChoice(state, model) }
    if (session.state == "blocked") item { InterruptedNotice(state, model) }
}

private fun LazyListScope.reviewContent(review: CodeReview) {
    if (review.checks.isNotEmpty()) {
        item { Text("Checks", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
        items(review.checks) { TestResult(it) }
    }
    item {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Changes", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Metadata("Revision ${review.revision.take(12)}")
        }
        if (review.truncated) Text("Showing part of the diff.", color = MaterialTheme.colorScheme.primary)
    }
    if (review.diff.isBlank() && review.files.isEmpty()) item { Metadata("No changes in this scope.") }
    item { ReviewPatch(review) }
}

@Composable
private fun WorkspaceChoice(
    state: CodeState,
    model: CodeViewModel,
) {
    if (!state.choosingWorkspace) {
        Targets(state, model)
        return
    }
    val targets = state.permissions?.targets.orEmpty()
    val choice = targets.singleOrNull { it.id == state.targetId }
    var open by remember(state.detail?.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (targets.isNotEmpty()) {
            OutlinedButton({ open = true }, enabled = !state.locked) {
                Text(choice?.name ?: "Choose repository")
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
        }
        if (choice == null) {
            Metadata(if (state.chatting) "Chat without a repository. You can add one later." else "Choose an available repository.")
        } else {
            Metadata("${choice.branch} · ${choice.host}")
            if (state.permissions?.customBranches == true || state.branchName.isNotBlank()) TaskBranchField(state, model)
        }
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Repository and host") },
            text = {
                LazyColumn(Modifier.selectableGroup()) {
                    item {
                        TextButton(onClick = {
                            model.draft(targetId = CHAT_TARGET)
                            open = false
                        }) { Text("Chat without a repository") }
                    }
                    items(targets, key = { it.id }) { target ->
                        TargetRow(state, model, target) { open = false }
                    }
                }
            },
            confirmButton = { TextButton({ open = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Targets(
    state: CodeState,
    model: CodeViewModel,
) {
    val targets = state.permissions?.targets.orEmpty()
    var showingAll by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Choose a repository",
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        GaiaCard(Modifier.fillMaxWidth()) {
            if (targets.size <= 3) {
                Column(Modifier.selectableGroup()) {
                    targets.forEach { target ->
                        TargetRow(state, model, target)
                    }
                }
            } else {
                val selected = targets.find { it.id == state.targetId }
                TextButton(onClick = { showingAll = true }, enabled = !state.locked) {
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(selected?.name ?: "Select repository", style = MaterialTheme.typography.titleMedium)
                        if (selected != null) Metadata("${selected.branch} · ${selected.host}")
                    }
                    Icon(Icons.Outlined.ArrowDropDown, null)
                }
            }
        }
        if (state.permissions?.customBranches == true || state.branchName.isNotEmpty()) {
            TaskBranchField(state, model)
        }
    }
    if (showingAll) {
        AlertDialog(
            title = { Text("Repositories") },
            onDismissRequest = { showingAll = false },
            confirmButton = { TextButton({ showingAll = false }) { Text("Cancel") } },
            text = {
                LazyColumn(Modifier.selectableGroup()) {
                    items(targets, key = { it.id }) { target ->
                        TargetRow(state, model, target) { showingAll = false }
                    }
                }
            },
        )
    }
}

@Composable
private fun TaskBranchField(
    state: CodeState,
    model: CodeViewModel,
) {
    OutlinedTextField(
        value = state.branchName,
        onValueChange = { model.draft(branchName = it) },
        label = { Text("Task branch (optional)") },
        placeholder = { Text("feature/calendar") },
        supportingText = {
            if (state.validBranch) {
                Text("Leave blank to use gaia/<task ID>.")
            } else {
                Text("Choose a valid new branch or clear this field.")
            }
        },
        isError = !state.validBranch,
        enabled = !state.locked,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable private fun TargetRow(
    state: CodeState,
    model: CodeViewModel,
    target: CodeTarget,
    onSelected: () -> Unit = {},
) {
    val selected = state.targetId == target.id
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .selectable(
                selected = selected,
                enabled = !state.locked,
                role = Role.RadioButton,
                onClick = {
                    model.draft(targetId = target.id)
                    onSelected()
                },
            ).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, enabled = !state.locked)
        Column(Modifier.padding(start = 12.dp)) {
            Text(target.name, style = MaterialTheme.typography.titleSmall)
            Metadata("${target.branch} · ${target.host}")
        }
    }
}

@Composable private fun ModelPicker(
    state: CodeState,
    model: CodeViewModel,
) {
    val permissions = state.permissions ?: return
    val selected = state.composerModel.orEmpty().ifBlank { "Default" }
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
    }
    if (!open) return
    AlertDialog(
        title = { Text("Model") },
        onDismissRequest = { open = false },
        confirmButton = { TextButton({ open = false }) { Text("Done") } },
        text = {
            ModelChoices(state, model, models.takeIf { canChange }.orEmpty(), levels) { open = false }
        },
    )
}

@Composable private fun ModelChoices(
    state: CodeState,
    model: CodeViewModel,
    models: List<String>,
    levels: List<String>,
    close: () -> Unit,
) {
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    val matches = remember(query, models) { models.matchingModels(query) }
    LazyColumn {
        if (models.isNotEmpty()) {
            item { SearchModels(query) { query = it } }
            if (matches.isEmpty()) item { Text("No matching models", Modifier.padding(vertical = 12.dp)) }
            items(matches) { candidate ->
                val selected = candidate == state.composerModel
                DropdownMenuItem(
                    text = { Text(candidate) },
                    onClick = {
                        focus.clearFocus()
                        if (!selected) model.draft(chosenModel = candidate.takeUnless { it == state.detail?.model })
                        if (state.permissions?.effortsFor(candidate).isNullOrEmpty()) close()
                    },
                    trailingIcon = { if (selected) Icon(Icons.Outlined.Check, "Selected") },
                )
            }
        }
        if (levels.isNotEmpty() && (models.isEmpty() || state.composerModel in matches)) {
            efforts(levels, state.reasoningEffort) {
                model.chooseReasoning(it)
                close()
            }
        }
    }
}

private fun LazyListScope.efforts(
    levels: List<String>,
    selected: String?,
    choose: (String?) -> Unit,
) {
    item {
        HorizontalDivider()
        Text("Reasoning effort", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
    }
    items(listOf(null) + levels) { effort ->
        DropdownMenuItem(
            text = { Text(if (effort == null) "Auto · Model default" else effortLabel(effort)) },
            onClick = { choose(effort) },
            trailingIcon = { if (selected == effort) Icon(Icons.Outlined.Check, "Selected") },
        )
    }
}

@Composable private fun SearchModels(
    query: String,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        query,
        change,
        Modifier.fillMaxWidth(),
        label = { Text("Search models") },
        singleLine = true,
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton({ change("") }) { Icon(Icons.Outlined.Close, "Clear model search") }
            }
        },
    )
}

private fun effortLabel(effort: String?) =
    when (effort) {
        null -> "Auto"
        "xhigh" -> "Extra high"
        else -> effort.replaceFirstChar { it.uppercase() }
    }

private val CodeState.showTurnModel get() =
    !viewingNew && (permissions?.canChooseTurnModel == true || permissions?.effortsFor(composerModel)?.isNotEmpty() == true)

private val CodeState.submitLabel get() =
    when {
        attaching -> "Attach and send"
        viewingNew && chatting -> "Start chat"
        viewingNew -> "Start task"
        else -> "Send follow-up"
    }

@Composable
private fun Composer(
    state: CodeState,
    model: CodeViewModel,
    focus: FocusRequester,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.viewingNew || state.showTurnModel) {
            ModelPicker(state, model)
        }
        OutlinedTextField(
            value = state.draft,
            onValueChange = { model.draft(it) },
            label = { Text(if (state.viewingNew) "What should GAIA work on?" else "Follow-up instructions") },
            enabled = !state.locked,
            minLines = if (state.viewingNew) 4 else 1,
            maxLines = 7,
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        Button(
            onClick = model::send,
            enabled = state.canSend,
            modifier = if (state.viewingNew) Modifier.fillMaxWidth() else Modifier.align(Alignment.End),
        ) {
            Text(state.submitLabel)
        }
    }
}

@Composable
private fun Summary(session: CodeSession) {
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { StateLabel(session) }
            Text(codeTaskText(session.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val source = if (session.chatOnly) "Chat · No repository" else "${session.repository} · ${session.branch}"
                Text(source, style = MaterialTheme.typography.bodyMedium)
                val model = session.model + session.reasoningEffort?.let { " · ${effortLabel(it)} reasoning" }.orEmpty()
                Metadata(if (session.chatOnly) model else "${session.host} · $model")
            }
            PendingAction(session)
            session.message?.takeIf { it.isNotBlank() }?.let { message ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SelectionContainer { Text(codeTaskText(message), style = MaterialTheme.typography.bodyMedium) }
            }
        }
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
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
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
