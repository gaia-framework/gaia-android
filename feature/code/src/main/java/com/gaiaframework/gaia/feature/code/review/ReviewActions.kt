package com.gaiaframework.gaia.feature.code.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeComment
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.failureDescription
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.feature.code.CodeState
import com.gaiaframework.gaia.feature.code.CodeViewModel
import com.gaiaframework.gaia.feature.code.Metadata

internal fun LazyListScope.reviewActions(
    state: CodeState,
    model: CodeViewModel,
) {
    val session = state.detail ?: return
    val permissions = state.permissions ?: return
    session.commitSha?.let { sha ->
        item { Metadata("Commit $sha") }
    }
    session.pullRequest?.let { url -> item { Metadata("${session.pullRequestLabel} · $url") } }
    val actions =
        CodeAction.entries.filter {
            it.available(session, permissions) && session.showInReview(it)
        }
    if (actions.isNotEmpty()) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEach { action ->
                    DecisionButton(state, action, model)
                }
            }
        }
    }
    if (session.comments.isNotEmpty()) {
        item { Text("Discussion", style = MaterialTheme.typography.titleMedium) }
        items(session.comments) { comment -> Comment(comment, session.review?.revision) }
    }
}

@Composable
private fun Comment(
    comment: CodeComment,
    revision: String?,
) {
    GaiaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val location = comment.path?.let { path -> comment.line?.let { "$path · Line $it" } ?: path }
            Metadata(location ?: "General comment")
            if (comment.revision != revision) Metadata("Earlier revision ${comment.revision.take(12)}")
            Text(comment.body)
        }
    }
}

private val CodeSession.pullRequestLabel
    get() =
        when {
            mergedSha != null -> "Merged"
            pullRequestReady -> "Ready for review"
            else -> "Draft pull request"
        }

private val CodeAction.label: String
    get() =
        when (this) {
            CodeAction.COMMENT -> "Add comment"
            CodeAction.RERUN -> "Rerun checks"
            CodeAction.COMMIT -> "Commit changes"
            CodeAction.PUSH -> "Push commit"
            CodeAction.DRAFT -> "Open draft pull request"
            CodeAction.READY -> "Mark ready for review"
            CodeAction.MERGE -> "Merge pull request"
        }

@Composable
private fun DecisionButton(
    state: CodeState,
    action: CodeAction,
    model: CodeViewModel,
) {
    val session = state.detail ?: return
    val permissions = state.permissions ?: return
    var pending by remember(action, permissions, session.id) { mutableStateOf<CodeSession?>(null) }
    OutlinedButton(
        onClick = {
            if (action == CodeAction.RERUN) {
                model.review(CodeDecision(session, action, permissions))
            } else {
                pending = session
            }
        },
        enabled = state.mayDecide && state.checkout.allows(action),
    ) {
        Text(action.label)
    }
    pending?.let { reviewed ->
        DecisionDialog(state, reviewed, action, onClose = { pending = null }, onSubmit = model::review)
    }
}

@Composable
private fun DecisionDialog(
    state: CodeState,
    reviewed: CodeSession,
    action: CodeAction,
    onClose: () -> Unit,
    onSubmit: (CodeDecision) -> Unit,
) {
    val permissions = state.permissions ?: return
    var input by remember { mutableStateOf(DecisionInput()) }
    val stale =
        !state.checkout.allows(action) || state.detail != reviewed || !action.available(reviewed, permissions) || state.error != null
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(action.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (stale) {
                    Text("This review changed. Close and check the latest revision.", color = MaterialTheme.colorScheme.error)
                } else {
                    val base = permissions.targets.singleOrNull { it.id == reviewed.targetId }?.branch
                    DecisionContent(reviewed, action, input, base) { input = it }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !stale && state.mayDecide && input.valid(action, reviewed),
                onClick = {
                    onSubmit(input.decision(action, reviewed, permissions))
                    onClose()
                },
            ) {
                Text(action.confirmationLabel)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

private val CodeAction.confirmationLabel get() =
    when (this) {
        CodeAction.COMMENT -> "Post comment"
        CodeAction.DRAFT -> "Open draft"
        CodeAction.READY -> "Mark ready"
        else -> "Confirm $wireName"
    }

private data class DecisionInput(
    val body: String = "",
    val file: String? = null,
    val line: String = "",
) {
    fun valid(
        action: CodeAction,
        session: CodeSession,
    ): Boolean =
        when (action) {
            CodeAction.DRAFT -> CodeDecision.draftTitleValid(body)
            CodeAction.PUSH, CodeAction.READY -> true
            CodeAction.MERGE -> body == session.branch
            else -> body.isNotBlank() && (line.isEmpty() || line.toIntOrNull()?.let { it > 0 } == true)
        }

    fun decision(
        action: CodeAction,
        session: CodeSession,
        permissions: com.gaiaframework.code.CodeCapabilities,
    ) = CodeDecision(session, action, permissions, body.trim().ifBlank { null }, file, line.toIntOrNull())
}

@Composable
private fun DecisionContent(
    session: CodeSession,
    action: CodeAction,
    input: DecisionInput,
    base: String?,
    update: (DecisionInput) -> Unit,
) {
    val review = session.review ?: return
    Text("${session.repository} · ${session.branch}")
    Metadata(session.host)
    if (action == CodeAction.COMMENT) {
        Metadata("Revision ${review.revision.take(12)}")
        if (review.files.isNotEmpty()) FileLocation(session, input, update)
    } else {
        Metadata("Revision ${review.revision}")
        Metadata(review.changeSummary)
        session.destination?.let { Text("Destination · $it") }
        PublicationPrompt(session, action, base)
    }
    if (action != CodeAction.PUSH && action != CodeAction.READY) DecisionField(action, input, update)
}

@Composable
private fun PublicationPrompt(
    session: CodeSession,
    action: CodeAction,
    base: String?,
) {
    when (action) {
        CodeAction.PUSH -> Text("Push commit ${session.commitSha} to this destination?")
        CodeAction.DRAFT -> {
            Text("Open a draft pull request from ${session.branch} into $base?")
            Metadata("Pushed commit ${session.pushed}")
        }
        CodeAction.READY, CodeAction.MERGE -> {
            Metadata("Pushed commit ${session.pushed}")
            Text(requireNotNull(session.pullRequest))
            if (action == CodeAction.MERGE) {
                Text("This will update $base. Type ${session.branch} to confirm.", color = MaterialTheme.colorScheme.error)
            } else {
                Text("Mark this draft into $base ready for review? This can notify reviewers and trigger checks.")
            }
        }
        else -> Text("This creates a commit in the checkout. Pushing requires a separate decision.")
    }
}

private val CodeAction.fieldLabel
    get() =
        when (this) {
            CodeAction.COMMENT -> "Comment"
            CodeAction.DRAFT -> "Pull request title"
            CodeAction.MERGE -> "Task branch"
            else -> "Commit message"
        }

@Composable private fun DecisionField(
    action: CodeAction,
    input: DecisionInput,
    update: (DecisionInput) -> Unit,
) {
    val draft = action == CodeAction.DRAFT
    val single = draft || action == CodeAction.MERGE
    OutlinedTextField(
        value = input.body,
        onValueChange = { update(input.copy(body = it)) },
        label = { Text(action.fieldLabel) },
        singleLine = single,
        isError = draft && input.body.isNotEmpty() && !CodeDecision.draftTitleValid(input.body),
        supportingText = if (draft) ({ Text("${input.body.length} / 200") }) else null,
        modifier = Modifier.fillMaxWidth(),
        minLines = if (single) 1 else 2,
        maxLines = if (single) 1 else 5,
    )
}

@Composable
private fun FileLocation(
    session: CodeSession,
    input: DecisionInput,
    update: (DecisionInput) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        OutlinedButton(onClick = { expanded = true }) { Text(input.file ?: "Whole revision") }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            val paths =
                session.review
                    ?.files
                    .orEmpty()
                    .map { it.path }
            for (path in listOf(null) + paths) {
                DropdownMenuItem(
                    text = { Text(path ?: "Whole revision") },
                    onClick = {
                        update(input.copy(file = path, line = ""))
                        expanded = false
                    },
                )
            }
        }
    }
    if (input.file != null) {
        OutlinedTextField(
            value = input.line,
            onValueChange = { value -> update(input.copy(line = value)) },
            label = { Text("Line number (optional)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = input.line.isNotEmpty() && (input.line.toIntOrNull() ?: 0) <= 0,
        )
    }
}

private fun CodeSession.showInReview(action: CodeAction) = action != CodeAction.RERUN || failureDescription() == null
