package com.gaiaframework.gaia.feature.tasks

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.max
import kotlin.math.min

internal data class WorkflowWire(
    val link: GraphLink,
    val points: List<Offset>,
    val direction: Offset,
)

internal fun workflowWires(
    diagram: WorkflowDiagram,
    drag: Pair<String, GraphPoint>?,
    subset: List<GraphLink> = diagram.links,
): List<WorkflowWire> {
    val positions = diagram.nodes.associate { it.id to it.position }.let { if (drag == null) it else it + drag }
    val cards = positions.values.map { Rect(it.x, it.y, it.x + NODE_WIDTH, it.y + NODE_HEIGHT) }
    val obstacles = cards.map { it.inflate(7f) }
    val outgoing = diagram.links.groupBy { it.from }
    val axes = preferredAxis(positions, diagram.links)
    return subset.mapNotNull { link ->
        val from = positions[link.from] ?: return@mapNotNull null
        val to = positions[link.to] ?: return@mapNotNull null
        val ports = edgePorts(Offset(from.x, from.y), Offset(to.x, to.y), NODE_WIDTH, NODE_HEIGHT, axes)
        val siblings = outgoing.getValue(link.from)
        val lane = (siblings.indexOf(link) - (siblings.size - 1) / 2f) * 12f
        val portOffset = Offset(-ports.direction.y, ports.direction.x) * lane.coerceIn(-21f, 21f)
        val start = ports.start + portOffset
        val points = wirePoints(start, ports.end, ports.direction, cards, obstacles)
        if (points.isEmpty()) null else WorkflowWire(link, points, ports.direction)
    }
}

internal fun wirePoints(
    start: Offset,
    end: Offset,
    direction: Offset,
    cards: List<Rect>,
    padded: List<Rect>,
): List<Offset> {
    val outside = start + direction * 17f
    val before = end - direction * 17f
    if (segmentClear(start, outside, cards) && segmentClear(before, end, cards)) {
        val points = orthogonalRoute(outside, before, padded)
        if (points.isNotEmpty()) return listOf(start) + points + end
    }
    return orthogonalRoute(start, end, cards)
}

private fun preferredAxis(
    nodes: Map<String, GraphPoint>,
    links: List<GraphLink>,
): WorkflowOrientation? {
    val deltas =
        links.mapNotNull { edge ->
            val a = nodes[edge.from] ?: return@mapNotNull null
            nodes[edge.to]?.let { b -> GraphPoint(b.x - a.x, b.y - a.y) }
        }
    val fraction = deltas.size * 0.85f
    return when {
        deltas.count { it.x > NODE_WIDTH } > fraction -> WorkflowOrientation.Across
        deltas.count { it.y > NODE_HEIGHT } > fraction -> WorkflowOrientation.Down
        else -> null
    }
}

private fun segmentClear(
    a: Offset,
    b: Offset,
    obstacles: List<Rect>,
): Boolean =
    obstacles.none { box ->
        if (a.x == b.x) {
            a.x > box.left && a.x < box.right && max(a.y, b.y) > box.top && min(a.y, b.y) < box.bottom
        } else {
            a.y > box.top && a.y < box.bottom && max(a.x, b.x) > box.left && min(a.x, b.x) < box.right
        }
    }

internal fun orthogonalRoute(
    start: Offset,
    end: Offset,
    boxes: List<Rect>,
): List<Offset> {
    fun inside(point: Offset) = boxes.any { point.x > it.left && point.x < it.right && point.y > it.top && point.y < it.bottom }
    if (inside(start) || inside(end)) return emptyList()
    val midX = (start.x + end.x) / 2f
    val midY = (start.y + end.y) / 2f
    val candidates =
        listOf(
            listOf(start, Offset(midX, start.y), Offset(midX, end.y), end),
            listOf(start, Offset(start.x, midY), Offset(end.x, midY), end),
        )
    val simple = candidates.firstOrNull { path -> path.zipWithNext().all { (a, b) -> segmentClear(a, b, boxes) } }
    if (simple != null) return simple.distinct()
    return routeAroundCards(start, end, boxes)
}

private fun routeAroundCards(
    start: Offset,
    end: Offset,
    boxes: List<Rect>,
): List<Offset> {
    val xs = (boxes.flatMap { listOf(it.left, it.right) } + listOf(start.x, end.x)).distinct().sorted()
    val ys = (boxes.flatMap { listOf(it.top, it.bottom) } + listOf(start.y, end.y)).distinct().sorted()

    fun at(cell: Int) = Offset(xs[cell % xs.size], ys[cell / xs.size])
    val first = ys.indexOf(start.y) * xs.size + xs.indexOf(start.x)
    val last = ys.indexOf(end.y) * xs.size + xs.indexOf(end.x)
    val prior = IntArray(xs.size * ys.size) { -1 }
    val pending = ArrayDeque(listOf(first))
    prior[first] = first
    while (pending.isNotEmpty() && prior[last] < 0) {
        val current = pending.removeFirst()
        for (next in neighbors(current, xs.size, ys.size)) {
            if (prior[next] == -1 && segmentClear(at(current), at(next), boxes)) {
                prior[next] = current
                pending.addLast(next)
            }
        }
    }
    if (prior[last] == -1) return emptyList()
    val path = generateSequence(last) { if (it == first) null else prior[it] }.map(::at).toList().asReversed()
    return removeStraightWaypoints(path)
}

private fun removeStraightWaypoints(path: List<Offset>): List<Offset> =
    path.filterIndexed { index, _ ->
        val a = path.getOrNull(index - 1)
        val b = path.getOrNull(index + 1)
        a == null || b == null || (a.x != b.x && a.y != b.y)
    }

private fun neighbors(
    index: Int,
    width: Int,
    height: Int,
): List<Int> =
    buildList {
        val x = index % width
        val y = index / width
        if (x > 0) add(index - 1)
        if (x < width - 1) add(index + 1)
        if (y > 0) add(index - width)
        if (y < height - 1) add(index + width)
    }
