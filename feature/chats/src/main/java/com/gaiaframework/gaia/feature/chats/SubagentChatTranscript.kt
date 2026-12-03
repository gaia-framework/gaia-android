package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.RunStatus

internal fun LazyListScope.childTranscript(
    state: SubagentsUiState,
    onOpenLink: (String) -> Unit,
    displayState: ChatsUiState,
    selectedRunId: String?,
    highlightedInstructionId: String?,
) {
    val messages = subagentChatMessages(state, selectedRunId)
    items(messages, key = { "message:${it.id}" }) { message ->
        Column(Modifier.fillMaxWidth().testTag("SubagentTranscriptMessage:${message.id}").padding(vertical = 4.dp)) {
            subagentChatRun(message, messages, state.runs)?.let { run ->
                Text(
                    listOfNotNull(assignmentStatus(run), assignmentDuration(run)).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SubagentMessageContent(message, displayState, onOpenLink, message.id == highlightedInstructionId)
        }
    }
    items(unlinkedChatReports(state, selectedRunId), key = { "report:${it.id}" }) { report ->
        Text(report.message, Modifier.testTag("SubagentProgressReport:${report.id}"))
    }
    state.recovery
        ?.partialContent
        ?.takeIf {
            it.isNotEmpty() &&
                state.recovery.run.status in
                setOf(RunStatus.QUEUED, RunStatus.RUNNING, RunStatus.WAITING_FOR_APPROVAL, RunStatus.WAITING_FOR_SUBAGENTS) &&
                (selectedRunId == null || state.recovery.run.id == selectedRunId)
        }?.let {
            val partial = it
            item("partial-response") {
                Column(Modifier.testTag("SubagentPartialResponse")) {
                    Text("Current child response", style = MaterialTheme.typography.labelLarge)
                    MessageContentItems(partial, displayState, onOpenLink)
                }
            }
        }
}

@Composable
private fun SubagentMessageContent(
    message: ConversationMessage,
    displayState: ChatsUiState,
    onOpenLink: (String) -> Unit,
    highlighted: Boolean = false,
) {
    if (message.role == "user") {
        Surface(
            color = if (highlighted) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(14.dp),
        ) {
            Column(Modifier.padding(12.dp)) { MessageContentItems(message.content, displayState, onOpenLink) }
        }
    } else {
        MessageContentItems(message.content, displayState, onOpenLink)
    }
}
