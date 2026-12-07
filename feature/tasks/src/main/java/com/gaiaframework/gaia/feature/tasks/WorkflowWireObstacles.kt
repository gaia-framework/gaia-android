package com.gaiaframework.gaia.feature.tasks

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect

/** Shared by every connection in one routing pass. Rectangles have open interiors so wires can follow their edges. */
internal class WorkflowWireObstacles(
    val boxes: List<Rect>,
) {
    private val rows = mutableMapOf<Float, List<ClosedFloatingPointRange<Float>>>()
    private val columns = mutableMapOf<Float, List<ClosedFloatingPointRange<Float>>>()

    fun clear(
        a: Offset,
        b: Offset,
    ): Boolean {
        val vertical = a.x == b.x
        val start = if (vertical) minOf(a.y, b.y) else minOf(a.x, b.x)
        val end = if (vertical) maxOf(a.y, b.y) else maxOf(a.x, b.x)
        val intervals =
            if (vertical) {
                columns.getOrPut(a.x) {
                    merge(boxes.filter { a.x > it.left && a.x < it.right }.map { it.top..it.bottom })
                }
            } else {
                rows.getOrPut(a.y) {
                    merge(boxes.filter { a.y > it.top && a.y < it.bottom }.map { it.left..it.right })
                }
            }
        val match = intervals.binarySearchBy(start) { it.endInclusive }
        val next = if (match < 0) -match - 1 else match + 1
        return next == intervals.size || intervals[next].start >= end
    }

    private fun merge(ranges: List<ClosedFloatingPointRange<Float>>): List<ClosedFloatingPointRange<Float>> =
        buildList {
            for (range in ranges.sortedBy { it.start }) {
                val previous = lastOrNull()
                if (previous != null && range.start < previous.endInclusive) {
                    this[lastIndex] = previous.start..maxOf(previous.endInclusive, range.endInclusive)
                } else {
                    add(range)
                }
            }
        }
}
