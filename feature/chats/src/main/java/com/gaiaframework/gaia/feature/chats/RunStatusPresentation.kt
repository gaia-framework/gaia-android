package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ImageResultProjection
import com.gaiaframework.gaia.core.model.PresentationTool
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.generatedMusicIds
import com.gaiaframework.gaia.core.model.generatedVideoIds
import java.time.Instant
import java.time.format.DateTimeParseException

internal val Run.isTerminal: Boolean
    get() = status in setOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED)

internal val Run.isActive: Boolean
    get() = status in setOf(RunStatus.QUEUED, RunStatus.RUNNING, RunStatus.WAITING_FOR_APPROVAL, RunStatus.WAITING_FOR_SUBAGENTS)

internal fun ChatsUiState.usingTool(): Boolean =
    executionPause == null &&
        !runReconnecting &&
        streamedContent.any { it.type == "tool_invocation" && it.status in activeToolStates }

private val activeToolStates = setOf("started", "executing", "running")

internal fun Run.statusLabel(
    approval: Boolean = false,
    reconnecting: Boolean = false,
): String {
    val waiting = waitingLabel()
    return when {
        isTerminal -> status.name.lowercase().replaceFirstChar(Char::titlecase)
        statusDetail == "cancelling" -> "Cancelling"
        approval || waitingForApproval -> "Waiting for approval"
        waiting != null -> waiting
        reconnecting -> "Reconnecting"
        else -> defaultStatusLabel()
    }
}

private val Run.waitingForApproval: Boolean
    get() = status == RunStatus.WAITING_FOR_APPROVAL || statusDetail == "waiting_for_approval"

private fun Run.defaultStatusLabel(): String =
    when (status) {
        RunStatus.QUEUED -> "Queued"
        RunStatus.RUNNING -> "Running"
        RunStatus.WAITING_FOR_SUBAGENTS -> "Waiting for subagents"
        else -> "Status unavailable"
    }

private fun Run.waitingLabel(): String? =
    when (statusDetail) {
        "waiting_for_budget" -> "Waiting for budget"
        "waiting_for_subagents" -> "Waiting for subagents"
        "waiting_for_workspace" -> "Preparing workspace"
        "waiting_for_voice_context" -> "Waiting for your response"
        "waiting_for_recovery" -> "Waiting to resume"
        else -> null
    }

internal fun Run.elapsedSeconds(nowMillis: Long): Long? {
    val start = createdAt.epochMillis() ?: return null
    val end = if (isTerminal) completedAt.epochMillis() ?: return null else nowMillis
    return ((end - start).coerceAtLeast(0) / 1000)
}

private fun String?.epochMillis(): Long? =
    try {
        this?.let { Instant.parse(it).toEpochMilli() }
    } catch (_: DateTimeParseException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

internal fun formatRunDuration(seconds: Long?): String =
    when {
        seconds == null -> "Duration unavailable"
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${(seconds % 60).toString().padStart(2, '0')}s"
        else -> "${seconds / 3600}h ${(seconds / 60 % 60).toString().padStart(2, '0')}m"
    }

internal data class RunStatusAnchors(
    val rows: Map<String, Run>,
    val unanchored: List<Run>,
)

// One slot per run, including the gap before history catches up with the live stream.
internal fun ChatsUiState.statusAnchors(
    rows: List<ChatTimelineRow>,
    companion: Run?,
    inspectable: Boolean = false,
): RunStatusAnchors {
    val visible = if (showRunStatusAndDuration) runs else emptyList()
    val inline = companion?.takeIf { it.conversationId == selectedConversationId }
    val statuses = if (inline == null || visible.any { it.id == inline.id }) visible else visible + inline
    val anchored = runStatusAnchors(rows, statuses, this)
    if (!inspectable) return anchored
    val replies = rows.mapNotNull { subagentParent(it.message) }.toSet()
    val withoutReply =
        statuses.filter { run ->
            run.status in setOf(RunStatus.FAILED, RunStatus.CANCELLED) && run.id !in replies && run !in anchored.rows.values
        }
    return anchored.copy(unanchored = anchored.unanchored + withoutReply)
}

/** Keep every message intact and attach one row to its first visible assistant/tool segment. */
internal fun runStatusAnchors(
    messages: List<ChatTimelineRow>,
    runs: List<Run>,
    settings: ChatsUiState,
): RunStatusAnchors {
    val byId = runs.associateBy(Run::id)
    val byResult = runs.filter { it.resultMessageId != null }.associateBy(Run::resultMessageId)

    fun ConversationMessage.run(): Run? = runId?.let(byId::get) ?: byResult[id]
    val voiceIds = messages.filter { it.message.voice != null }.mapNotNull { it.message.run()?.id }.toSet()
    val anchored = mutableSetOf<String>()
    val rows =
        messages
            .mapNotNull { row ->
                val message = row.message
                val run = message.run()?.takeUnless { it.id in voiceIds } ?: return@mapNotNull null
                if (message.canAnchor(settings) && anchored.add(run.id)) row.key to run else null
            }.toMap()
    return RunStatusAnchors(rows, runs.filter { it.isActive && it.id !in anchored && it.id !in voiceIds })
}

private fun ConversationMessage.canAnchor(settings: ChatsUiState): Boolean =
    role in setOf("assistant", "tool") &&
        voice == null &&
        content.any { it.visible(settings) }

private fun RunContent.visible(settings: ChatsUiState): Boolean =
    when (type) {
        "intermediate_text" -> settings.showIntermediateMessages && !text.isNullOrBlank()
        "reasoning_text" -> settings.showReasoning && !text.isNullOrBlank()
        "tool_invocation" ->
            settings.showToolInvocations ||
                hasVisibleResult()
        "text" -> !text.isNullOrBlank()
        else -> true
    }

private fun RunContent.hasVisibleResult() =
    PresentationTool.completed(this) ||
        ImageResultProjection.images(this).isNotEmpty() ||
        generatedVideoIds().isNotEmpty() ||
        generatedMusicIds().isNotEmpty()
