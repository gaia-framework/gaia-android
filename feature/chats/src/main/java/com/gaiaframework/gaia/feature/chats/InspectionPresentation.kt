package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.InspectionEvent
import com.gaiaframework.gaia.core.model.InspectionNode
import com.gaiaframework.gaia.core.model.RunInspection
import com.gaiaframework.gaia.core.model.RunOperation
import java.text.NumberFormat
import java.time.Instant
import java.time.format.DateTimeParseException

internal fun String.displayKey(): String =
    replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .replace('_', ' ')
        .lowercase()
        .replaceFirstChar(Char::titlecase)

internal fun Long?.number(): String = this?.let { NumberFormat.getIntegerInstance().format(it) } ?: "—"

internal fun Number?.durationLabel(): String {
    val ms = this?.toDouble()?.takeIf { it.isFinite() && it >= 0 } ?: return "—"
    return when {
        ms < 1 -> if (ms == 0.0) "0 ms" else "<1 ms"
        ms < 1000 -> "%.0f ms".format(ms)
        ms < 60000 -> "%.2f s".format(ms / 1000)
        else -> formatRunDuration((ms / 1000).toLong())
    }
}

private fun String?.millis(): Long? =
    try {
        this?.let { Instant.parse(it).toEpochMilli() }
    } catch (_: DateTimeParseException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

internal fun String?.since(start: String): Long? {
    val first = start.millis() ?: return null
    val last = millis() ?: return null
    return (last - first).takeIf { it >= 0 && last >= first }
}

/** Union of complete request-to-decision intervals. Parallel approvals do not multiply wall time. */
internal fun RunInspection.approvalWait(): Long? {
    val wall = completedAt.since(createdAt) ?: return null
    val events = timeline.filter { it.kind == "approval" }
    if (events.isEmpty() || "records_limited" in gaps) return null
    val intervals =
        events.map {
            approvalInterval(it, createdAt, wall) ?: return null
        }
    var through = 0L
    return intervals.sortedBy { it.first }.sumOf { (start, end) ->
        val additional = (end - maxOf(through, start)).coerceAtLeast(0)
        through = maxOf(through, end)
        additional
    }
}

private fun approvalInterval(
    event: InspectionEvent,
    createdAt: String,
    wall: Long,
): Pair<Long, Long>? {
    val start = event.at.since(createdAt) ?: return null
    val end = event.decidedAt.since(createdAt)?.takeIf { time -> time in start..wall } ?: return null
    return start to end
}

internal val InspectionEvent.title: String
    get() =
        when (kind) {
            "tool" -> name ?: "Tool"
            "reservation" -> "Model reservation"
            "state" -> state?.displayKey() ?: "State"
            else -> kind.displayKey()
        }

/** Absolute positions preserve gaps and overlaps. Missing durations use no bar. */
internal class ExecutionScale(
    run: RunInspection,
    operations: List<RunOperation>,
) {
    private val start = run.createdAt
    private val width =
        maxOf(
            run.completedAt.since(start)?.toDouble() ?: 0.0,
            operations.maxOfOrNull { operation ->
                (operation.at.since(start) ?: 0L) + (operation.durationMs?.takeIf { it.isFinite() && it >= 0 } ?: 0.0)
            } ?: 0.0,
        )

    fun position(operation: RunOperation): Pair<Float, Float>? {
        val offset = operation.at.since(start) ?: return null
        val duration = operation.durationMs?.takeIf { it.isFinite() && it > 0 } ?: return null
        if (width <= 0) return null
        return (offset / width).toFloat() to (duration / width).toFloat()
    }
}

internal data class TreeRow(
    val node: InspectionNode,
    val depth: Int,
)

/** Preserve sibling order and include orphaned retained nodes once, even if a parent is unavailable. */
internal fun treeRows(nodes: List<InspectionNode>): List<TreeRow> {
    val children = nodes.groupBy { it.parentRunId }
    val ids = nodes.mapTo(mutableSetOf()) { it.runId }
    val pending = ArrayDeque<TreeRow>()
    val result = mutableListOf<TreeRow>()
    val seen = mutableSetOf<String>()
    val roots = nodes.filter { it.parentRunId !in ids }
    for (node in roots + nodes) {
        pending.add(TreeRow(node, 0))
        while (pending.isNotEmpty()) {
            val row = pending.removeLast()
            if (!seen.add(row.node.runId)) continue
            result.add(row)
            children[row.node.runId].orEmpty().asReversed().forEach {
                pending.add(TreeRow(it, row.depth + 1))
            }
        }
    }
    return result
}
