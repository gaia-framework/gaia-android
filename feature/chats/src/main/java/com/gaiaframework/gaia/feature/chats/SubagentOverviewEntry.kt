package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.Subagent
import java.time.Instant

internal data class SubagentOverviewEntry(
    val worker: Subagent,
    val parentRunId: String,
)

/** Parent participation is history, not another retained worker. Selected detail wins equal revisions. */
internal fun SubagentsUiState.conversationWorkerEntries(): List<SubagentOverviewEntry> {
    val observed =
        taskGroups.flatMap { group -> group.workers.map { SubagentOverviewEntry(it, group.parent.id) } } +
            workers.map { SubagentOverviewEntry(it, parentRunId ?: it.parentRunId) }
    val entries = linkedMapOf<String, SubagentOverviewEntry>()
    observed.forEach { entry ->
        val prior = entries[entry.worker.id]
        if (prior == null || entry.worker.revision >= prior.worker.revision) {
            entries[entry.worker.id] = entry.copy(worker = entry.worker.retainingKnownContext(prior?.worker))
        }
    }
    return entries.values.toList()
}

internal fun SubagentsUiState.visibleWorkerEntries(): List<SubagentOverviewEntry> =
    if (selectedId != null) {
        listOfNotNull(
            conversationWorkerEntries().firstOrNull { it.worker.id == selectedId }?.let {
                it.copy(
                    parentRunId =
                        parentRunId ?: it.parentRunId,
                )
            },
        )
    } else {
        val focusedMembers =
            taskGroups
                .firstOrNull { it.parent.id == focusedParentRunId }
                ?.workers
                .orEmpty()
                .map(Subagent::id)
                .toSet()
        conversationWorkerEntries().map { entry ->
            if (entry.worker.id in focusedMembers) entry.copy(parentRunId = checkNotNull(focusedParentRunId)) else entry
        }
    }

internal fun assignmentParentTitle(
    run: Run,
    parents: List<Run>,
    messages: List<ConversationMessage>,
): String {
    val parent = parents.firstOrNull { it.id == run.parentRunId }
    val triggerId = parent?.triggerMessageId?.takeIf(String::isNotBlank)
    val trigger = messages.firstOrNull { triggerId != null && it.id == triggerId && it.role == "user" }
    return subagentTaskTitle(trigger?.plainText(), run.parentRunId?.let { "Parent task ${it.take(8)}" } ?: "Parent context unavailable")
}

internal fun assignmentResult(
    run: Run,
    messages: List<ConversationMessage>,
): ConversationMessage? =
    messages.firstOrNull {
        !run.resultMessageId.isNullOrBlank() && it.id == run.resultMessageId && it.role == "assistant" && it.belongsToAssignment(run)
    }

internal fun assignmentResultPreview(
    run: Run,
    messages: List<ConversationMessage>,
): String {
    val result = assignmentResult(run, messages) ?: return "No saved result available for this assignment."
    return result.plainText().takeIf(String::isNotBlank)?.let(::plainSubagentPreview)
        ?: "Saved result contains no text. View assignment to inspect its content."
}

internal fun ConversationMessage.belongsToAssignment(run: Run): Boolean =
    belongsToChildConversation(run) &&
        if (runId != null) runId == run.id else matchesMessageIdentity(run.resultMessageId) || matchesMessageIdentity(run.triggerMessageId)

private fun ConversationMessage.matchesMessageIdentity(expected: String?) = !expected.isNullOrBlank() && id == expected

internal fun ConversationMessage.plainText(): String = content.filter { it.type == "text" }.mapNotNull { it.text }.joinToString("\n\n")

private fun ConversationMessage.belongsToChildConversation(run: Run) = conversationId == null || conversationId == run.conversationId

internal fun elapsedLabel(worker: Subagent): String =
    runCatching {
        val timestamp = Instant.parse(worker.lastActivityAt ?: worker.createdAt ?: return "")
        val label = if (worker.lastActivityAt != null) "Last active" else "Created"
        " - $label $timestamp"
    }.getOrDefault("")
