package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.Subagent

internal data class ChildRunSnapshot(
    val runs: List<Run> = emptyList(),
    val runId: String? = null,
    val recovery: RunRecovery? = null,
    val messages: List<ConversationMessage> = emptyList(),
    val worker: Subagent? = null,
)

internal class ChildRunInspector(
    private val workers: SubagentRepository,
    private val runs: RunRepository,
    private val conversations: ConversationRepository,
) {
    suspend fun inspect(
        worker: Subagent?,
        preferredRunId: String?,
        includeContent: Boolean = true,
        preferredParentRunId: String? = null,
    ): ChildRunSnapshot {
        if (worker == null) return ChildRunSnapshot()
        val canonical = canonicalWorker(worker)
        if (!includeContent) return activitySnapshot(canonical)
        val childRuns = allRuns(canonical.id)
        require(
            childRuns.all { it.conversationId == canonical.conversationId && (it.subagentId == null || it.subagentId == canonical.id) },
        ) {
            "Assignment history ownership changed"
        }
        if (preferredRunId != null && childRuns.none { it.id == preferredRunId }) {
            return ChildRunSnapshot(runs = childRuns, runId = preferredRunId, worker = canonical)
        }
        val runId = assignmentRunId(childRuns, canonical, preferredRunId, preferredParentRunId)
        val recovery = readRecovery(canonical, runId)
        return ChildRunSnapshot(
            childRuns,
            runId,
            recovery,
            conversations.messages(canonical.conversationId).withChildRunIdentities(canonical.conversationId, childRuns, recovery),
            canonical,
        )
    }

    private suspend fun activitySnapshot(worker: Subagent): ChildRunSnapshot {
        val runId = worker.currentRunId ?: worker.latestRunId
        return ChildRunSnapshot(runId = runId, recovery = readRecovery(worker, runId)?.copy(partialContent = emptyList()), worker = worker)
    }

    private suspend fun canonicalWorker(worker: Subagent): Subagent {
        val detail = workers.get(worker.id)
        require(detail.id == worker.id && detail.parentRunId == worker.parentRunId && detail.conversationId == worker.conversationId)
        return detail.retainingKnownContext(worker)
    }

    private suspend fun readRecovery(
        worker: Subagent,
        runId: String?,
    ): RunRecovery? {
        val recovery = runId?.let { runs.recovery(it) }
        require(recovery == null || recovery.belongsToWorker(worker, runId))
        return recovery
    }

    private suspend fun allRuns(workerId: String): List<Run> =
        buildList {
            var cursor: String? = null
            val seen = mutableSetOf<String>()
            do {
                val page = workers.runs(workerId, cursor)
                addAll(page.items)
                cursor = page.nextCursor
                check(cursor == null || seen.add(cursor)) { "Repeated child Run cursor" }
            } while (cursor != null)
        }
}

private fun RunRecovery.belongsToWorker(
    worker: Subagent,
    runId: String?,
) = run.id == runId && run.conversationId == worker.conversationId && (run.subagentId == null || run.subagentId == worker.id)

/** Saved messages can omit runId; bind only canonical message IDs from this child's Runs. */
internal fun List<ConversationMessage>.withChildRunIdentities(
    conversationId: String,
    childRuns: List<Run>,
    recovery: RunRecovery?,
): List<ConversationMessage> {
    val identities =
        (childRuns + listOfNotNull(recovery?.run))
            .filter { it.conversationId == conversationId }
            .mapNotNull { run -> run.resultMessageId?.takeIf(String::isNotBlank)?.let { it to run.id } } +
            listOfNotNull(
                recovery
                    ?.takeIf { it.run.conversationId == conversationId }
                    ?.let { current -> current.partialMessageId?.takeIf(String::isNotBlank)?.let { it to current.run.id } },
            )
    val unambiguous = identities.groupBy({ it.first }, { it.second }).mapValues { it.value.distinct().singleOrNull() }
    return map { message ->
        if (message.runId == null && (message.conversationId == null || message.conversationId == conversationId)) {
            message.copy(runId = unambiguous[message.id])
        } else {
            message
        }
    }
}

private fun assignmentRunId(
    childRuns: List<Run>,
    worker: Subagent,
    preferredRunId: String?,
    preferredParentRunId: String?,
): String? =
    if (preferredParentRunId != null && preferredRunId == null) {
        childRuns.firstOrNull { it.parentRunId == preferredParentRunId }?.id
    } else {
        preferredRunId?.takeIf { id -> childRuns.any { it.id == id } } ?: worker.currentRunId ?: worker.latestRunId
    }
