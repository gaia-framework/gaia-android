package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

private val baseRef = Regex("""[\w-][\w./-]{0,90}""")

internal fun Draft.linkedSource(): String? {
    val parts = steps.singleOrNull()?.split(' ') ?: return null
    if (parts.size != 5 || parts.first() != "apply-patch" || !parts.last().startsWith("gaia/")) return null
    return "draft-pr ${parts[1]} ${parts.last()}"
}

internal fun validTarget(
    source: String,
    branch: String,
) = baseRef.matches(branch) &&
    ".." !in branch &&
    "//" !in branch &&
    !branch.endsWith('/') &&
    !branch.endsWith('.') &&
    !source.endsWith(" $branch")

@Composable
internal fun PatchPullRequest(
    draft: Draft,
    enabled: Boolean,
    add: (Draft) -> Unit,
) {
    val source = draft.linkedSource() ?: return
    var open by remember(source) { mutableStateOf(false) }
    TextButton({ open = true }, enabled = enabled) { Text("Add a draft pull request") }
    if (!open) return
    var branch by remember(source) { mutableStateOf("") }
    val valid = validTarget(source, branch)
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Add a draft pull request") },
        text = {
            Column {
                Supporting("Propose a draft from the new patch branch. Edit both steps before reviewing the plan.")
                OutlinedTextField(
                    value = branch,
                    onValueChange = { branch = it },
                    label = { Text("Target branch") },
                    placeholder = { Text("develop") },
                    singleLine = true,
                    isError = branch.isNotEmpty() && !valid,
                )
                if (valid) Text("$source $branch")
                if (branch.isNotEmpty() && !valid) Supporting("Enter a different, valid branch name.")
            }
        },
        confirmButton = {
            Button({
                open = false
                add(draft.copy(checks = draft.checks.trim() + "\n$source $branch"))
            }, enabled = valid && enabled) { Text("Add draft PR step") }
        },
        dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
    )
}
