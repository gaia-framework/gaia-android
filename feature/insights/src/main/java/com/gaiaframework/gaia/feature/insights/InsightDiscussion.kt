package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.features.InsightDiscussion
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant

@Composable
internal fun InsightSummary(
    entry: Insight,
    state: InsightsUiState,
    discussion: InsightDiscussion,
    navigate: (String, String?) -> Unit,
) {
    Text(entry.summary)
    if (!state.collecting || entry.state != "active" || entry.expiresAt.instant()?.isAfter(Instant.now()) != true) return
    // Keep private edits out of navigation, saved instance state and the user's other chat drafts.
    var draft by remember(entry.id, entry.revision, state.scope, discussion) { mutableStateOf<DiscussionDraft?>(null) }
    OutlinedButton(
        { draft = DiscussionDraft(entry, state.scope, discussion) },
        enabled = !state.busy && draft == null,
    ) { Text("Discuss with GAIA") }
    draft?.let { edit ->
        LaunchedEffect(edit) { edit.load() }
        DiscussionDialog(edit, state.scopeName, dismiss = { draft = null }) { route ->
            draft = null
            navigate(route, null)
        }
    }
}

@Composable
private fun DiscussionDialog(
    draft: DiscussionDraft,
    destination: String,
    dismiss: () -> Unit,
    open: (String) -> Unit,
) {
    val coroutine = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!draft.sending) dismiss() },
        title = { Text("Discuss with GAIA") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("New chat · $destination", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                when {
                    draft.error != null -> Text(draft.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    draft.message == null -> Text("Checking the latest insight…")
                    else -> DiscussionEditor(draft)
                }
            }
        },
        confirmButton = {
            if (draft.error == null) {
                Button({ coroutine.launch { draft.send()?.let(open) } }, enabled = draft.ready) {
                    Text(if (draft.sending) "Sending…" else "Send in new chat")
                }
            }
        },
        dismissButton = {
            TextButton(dismiss, enabled = !draft.sending) { Text(if (draft.error == null) "Cancel" else "Close") }
        },
    )
}

@Composable
private fun DiscussionEditor(draft: DiscussionDraft) {
    Text("Only your edited message will be sent. Cancel to leave Chats unchanged.")
    OutlinedTextField(
        value = draft.message.orEmpty(),
        onValueChange = { draft.message = it },
        label = { Text("Message") },
        enabled = !draft.sending,
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        minLines = 3,
        maxLines = 8,
    )
    Row(
        Modifier.fillMaxWidth().toggleable(draft.consent, !draft.sending, Role.Checkbox) { draft.consent = it }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(draft.consent, null, enabled = !draft.sending)
        Text("Use a regular chat that can use memory, even if Fresh is my default.", style = MaterialTheme.typography.bodyMedium)
    }
}

private class DiscussionDraft(
    private val entry: Insight,
    private val scope: InsightScope,
    private val discussion: InsightDiscussion,
) {
    var message by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var consent by mutableStateOf(false)
    var sending by mutableStateOf(false)
    val ready get() = !sending && consent && !message.isNullOrBlank()

    suspend fun load() {
        try {
            message = discussion.preview(entry, scope)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Couldn’t verify this insight. Refresh and review it again."
        }
    }

    suspend fun send(): String? {
        if (!ready) return null
        sending = true
        return try {
            val receipt = discussion.send(entry, scope, message.orEmpty())
            "chat/${receipt.conversationId}?runId=${receipt.runId}"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Couldn’t confirm delivery. Check Chats before trying again."
            message = null
            sending = false
            null
        }
    }
}
