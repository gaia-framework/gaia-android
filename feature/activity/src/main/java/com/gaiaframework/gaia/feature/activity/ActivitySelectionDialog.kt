package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.model.activity.gitHubSelection

@Composable
internal fun ActivitySelectionDialog(context: ActivityContext) {
    val state by context.state.collectAsStateWithLifecycle()
    val preview = state.selection
    if (!state.busy && preview == null && state.error == null) return
    AlertDialog(
        onDismissRequest = context::clear,
        title = { Text("Use in this draft?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (preview != null) {
                    Text(preview.title)
                    Supporting("One use · Expires ${preview.expiresAt.localTime()}")
                    Text("You can edit the steps. No approval transfers. Previewing the plan will save the selected steps.")
                }
                if (state.busy) Text("Checking access…")
                state.error?.let { Text(it) }
            }
        },
        confirmButton = {
            if (preview != null) Button(context::resolve, enabled = !state.busy) { Text("Use in draft") }
        },
        dismissButton = { TextButton(context::clear) { Text("Cancel") } },
    )
}

@Composable
internal fun LinkPicker(
    initial: String?,
    dismiss: () -> Unit,
    select: (String) -> Unit,
) {
    var link by remember { mutableStateOf(initial.orEmpty()) }
    val canonical = gitHubSelection(link)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Add GitHub link") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Supporting("Use a pull request or release from a repository selected in Insights. Extra URL parameters are removed.")
                OutlinedTextField(
                    link,
                    { link = it.take(2048) },
                    label = { Text("GitHub link") },
                    isError = link.isNotBlank() && canonical == null,
                    singleLine = true,
                )
                canonical?.let { Text("Verify this reference with GAIA?\n$it") }
            }
        },
        confirmButton = {
            Button({ canonical?.let(select) }, enabled = canonical != null) { Text("Check link") }
        },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}
