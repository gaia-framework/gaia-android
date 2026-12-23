package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.SubagentProgressReport
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Canonical message order stays intact; only durable identities select an assignment. */
internal fun subagentChatMessages(
    state: SubagentsUiState,
    selectedRunId: String?,
): List<ConversationMessage> {
    val worker = state.selectedWorker
    val run =
        state.runs.firstOrNull {
            it.id == selectedRunId &&
                it.conversationId == worker?.conversationId &&
                (it.subagentId == null || it.subagentId == worker.id)
        }
    val owned = state.messages.filter { it.conversationId == null || it.conversationId == worker?.conversationId }
    val messages =
        if (selectedRunId == null) {
            owned
        } else {
            owned.filter { run != null && it.belongsToAssignment(run) }
        }
    val seen = mutableSetOf<String>()
    val reports = ownedChatReports(state)
    return messages.map { message ->
        if (message.role != "assistant") {
            message
        } else {
            message.copy(
                content =
                    message.content.flatMap { item ->
                        val report = matchingChatReport(item, message, reports)
                        appendChatReport(item, report, seen, messages)
                    },
            )
        }
    }
}

private fun ownedChatReports(state: SubagentsUiState) =
    state.selectedWorker?.reports.orEmpty().filter { report ->
        report.subagentId == state.selectedId &&
            state.runs.any {
                it.id == report.childRunId &&
                    it.parentRunId == report.parentRunId &&
                    it.conversationId == state.selectedWorker?.conversationId
            }
    }

private fun appendChatReport(
    item: RunContent,
    report: SubagentProgressReport?,
    seen: MutableSet<String>,
    messages: List<ConversationMessage>,
): List<RunContent> {
    if (report == null || !seen.add(report.id)) return listOf(item)
    val marker = "subagent-progress:${report.id}"
    if (messages.any { row -> row.content.any { it.contentItemId == marker } }) return listOf(item)
    return listOf(item, RunContent(type = "text", text = report.message, contentItemId = marker))
}

private fun matchingChatReport(
    item: RunContent,
    message: ConversationMessage,
    reports: List<SubagentProgressReport>,
): SubagentProgressReport? {
    if (!isCompletedReport(item)) return null
    val value = (item.displayResult as? JsonObject)?.get("value") as? JsonObject ?: return null

    fun text(key: String) = (value[key] as? JsonPrimitive)?.content
    return reports.firstOrNull { report ->
        val identityMatches = text("id") == report.id && text("childRunId") == report.childRunId
        val ownerMatches = text("parentRunId") == report.parentRunId && text("subagentId") == report.subagentId
        identityMatches && ownerMatches && (message.runId == null || message.runId == report.childRunId)
    }
}

private fun isCompletedReport(item: RunContent): Boolean =
    item.type == "tool_invocation" && item.functionName == "subagent_report" && item.status == "completed" && item.pendingApproval == null

internal fun assignmentInstruction(
    run: Run,
    messages: List<ConversationMessage>,
): ConversationMessage? = messages.firstOrNull { it.role == "user" && it.id == run.triggerMessageId && it.belongsToAssignment(run) }

internal fun assignmentDuration(run: Run): String? =
    runCatching {
        val seconds = Duration.between(Instant.parse(run.createdAt), Instant.parse(run.completedAt)).seconds
        when {
            seconds < 0 -> null
            seconds < 60 -> "${seconds}s"
            seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
            else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
        }
    }.getOrNull()

internal fun assignmentCreated(run: Run): String? = assignmentTimestamp(run.createdAt)

internal fun assignmentTimestamp(createdAt: String?): String? =
    runCatching {
        Instant.parse(createdAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM))
    }.getOrNull()

/** Reports without a durable tool link remain visible without guessing their place in saved messages. */
internal fun unlinkedChatReports(
    state: SubagentsUiState,
    selectedRunId: String?,
): List<SubagentProgressReport> {
    val messages = subagentChatMessages(state, selectedRunId)
    return state.selectedWorker
        ?.reports
        .orEmpty()
        .filter { report ->
            report.subagentId == state.selectedId &&
                (selectedRunId == null || report.childRunId == selectedRunId) &&
                state.runs.any { run ->
                    run.id == report.childRunId &&
                        run.parentRunId == report.parentRunId &&
                        run.conversationId == state.selectedWorker?.conversationId &&
                        (run.subagentId == null || run.subagentId == state.selectedId)
                } &&
                messages.none { row -> row.content.any { it.contentItemId == "subagent-progress:${report.id}" } }
        }.distinctBy { it.id }
}

internal fun subagentChatRun(
    message: ConversationMessage,
    messages: List<ConversationMessage>,
    runs: List<Run>,
): Run? {
    if (message.role != "assistant") return null
    val run = runs.firstOrNull { message.runId == it.id || message.id == it.resultMessageId } ?: return null
    return run.takeIf {
        messages.firstOrNull { row -> row.role == "assistant" && (row.runId == it.id || row.id == it.resultMessageId) }?.id ==
            message.id
    }
}

internal fun assignmentCardOutcome(
    run: Run,
    messages: List<ConversationMessage>,
): String {
    val saved = messages.any { isAssignmentResult(it, run) }
    if (saved) return assignmentResultPreview(run, messages)
    run.errorMessage?.takeIf(String::isNotBlank)?.let { return it }
    return when (run.status) {
        com.gaiaframework.gaia.core.model.RunStatus.COMPLETED -> "Result content unavailable."
        com.gaiaframework.gaia.core.model.RunStatus.FAILED -> "No final result was saved."
        com.gaiaframework.gaia.core.model.RunStatus.CANCELLED -> "Stopped before a final result was saved."
        com.gaiaframework.gaia.core.model.RunStatus.QUEUED -> "Waiting to start."
        else -> "Result will appear when the work finishes."
    }
}

private fun isAssignmentResult(
    message: ConversationMessage,
    run: Run,
): Boolean = message.role == "assistant" && message.id == run.resultMessageId && message.belongsToAssignment(run)
