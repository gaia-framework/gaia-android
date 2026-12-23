package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.InspectedAssignment
import com.gaiaframework.gaia.core.model.InspectedAttempt
import com.gaiaframework.gaia.core.model.InspectionNode
import com.gaiaframework.gaia.core.model.RunInspection
import com.gaiaframework.gaia.core.model.RunUsage
import com.gaiaframework.gaia.core.model.TeamInspection
import com.gaiaframework.gaia.core.model.TeamTurnSummary

internal fun Int.attemptCount() = if (this == 1) "1 attempt" else "$this attempts"

internal fun isTeamInProgress(status: String) = status == "active" || status == "sealed"

internal fun TeamTurnSummary.label() = "${status.displayKey()} · $accepted of $tasks accepted · ${attempts.attemptCount()}"

internal data class AssignmentAttempt(
    val task: InspectedAssignment,
    val detail: InspectedAttempt,
    val child: InspectionNode?,
    val offset: Long?,
) {
    val label = "${task.key} · Attempt ${detail.attempt}"
    val role = detail.role ?: "Current role · ${task.role}"
    val worker = detail.worker?.let { "Worker $it" }
    val workerLabel = if (worker == null) role else "$worker · $role"
    val elapsed = detail.admittedAt?.let { detail.completedAt.since(it) }
}

/** Only bind a unique assignment to its exact retained child. Never substitute a role's most recent run. */
internal class TeamInspectionView(
    val team: TeamInspection,
    run: RunInspection,
) {
    private val nodes =
        run.tree
            ?.nodes
            .orEmpty()
            .groupBy { it.runId }
            .mapValues { it.value.singleOrNull() }
    private val occurrences =
        team.assignments
            .flatMap { it.attempts }
            .groupingBy { it.childRunId }
            .eachCount()
    val lead = nodes[run.runId]?.usage ?: run.usage
    val total = run.tree?.usage
    val start = team.startedAt ?: run.createdAt
    val attempts =
        team.assignments
            .flatMap { task ->
                task.attempts.map { attempt ->
                    val id = attempt.childRunId
                    val child =
                        nodes[id]?.takeIf {
                            id.isNotBlank() &&
                                id != run.runId &&
                                it.parentRunId == run.runId &&
                                occurrences[id] == 1
                        }
                    AssignmentAttempt(task, attempt, child, attempt.admittedAt.since(start))
                }
            }.sortedBy { it.offset ?: Long.MAX_VALUE }
    private val missing = attempts.any { it.child == null } || team.summary.attempts != attempts.size
    val partial = team.partial || run.tree?.partial != false || missing
    val active = isTeamInProgress(team.summary.status)
    val byWorker = attempts.groupBy { it.worker ?: "Task · ${it.task.key}" }
    val revisions = attempts.filter { it.detail.revisionRequested }
    val levels = assignmentLevels(team.assignments)
    private val latest = attempts.maxOfOrNull { it.detail.completedAt.since(start) ?: 0L }
    private val scale = maxOf(team.finishedAt.since(start) ?: 0L, latest ?: 0L)

    fun position(row: AssignmentAttempt): Pair<Float, Float>? {
        val offset = row.offset ?: return null
        val elapsed = row.elapsed ?: return null
        if (scale <= 0 || elapsed == 0L) return null
        return offset.toFloat() / scale to elapsed.toFloat() / scale
    }

    fun peer(runId: String): String =
        attempts.singleOrNull { it.detail.childRunId == runId && runId.isNotBlank() }?.label ?: "Unknown attempt"
}

/** Group a dependency graph into levels without duplicating shared prerequisites or losing incomplete branches. */
internal fun assignmentLevels(tasks: List<InspectedAssignment>): List<Pair<Int?, InspectedAssignment>> =
    buildList {
        val resolved = mutableSetOf<String>()
        var remaining = tasks
        var level = 0
        while (remaining.isNotEmpty()) {
            val (ready, pending) = remaining.partition { resolved.containsAll(it.dependsOn) }
            if (ready.isEmpty()) {
                pending.forEach { add(null to it) }
                break
            }
            ready.forEach {
                add(level to it)
                resolved.add(it.key)
            }
            level++
            remaining = pending
        }
    }

/** Sum only reported fields for a subset. The authoritative team total comes directly from the tree. */
internal fun List<AssignmentAttempt>.knownUsage(): RunUsage {
    val usages = mapNotNull { it.child }.distinctBy { it.runId }.map { it.usage }

    fun sum(field: (RunUsage) -> Long?) = usages.mapNotNull(field).reduceOrNull(Long::plus)

    return RunUsage(
        inputTokens = sum(RunUsage::inputTokens),
        outputTokens = sum(RunUsage::outputTokens),
        reportedCostMicroUnits = sum(RunUsage::reportedCostMicroUnits),
        estimatedCostMicroUnits = sum(RunUsage::estimatedCostMicroUnits),
        missingTokenReports = sum(RunUsage::missingTokenReports),
        unpriced = sum(RunUsage::unpriced),
    )
}
