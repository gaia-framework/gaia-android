package com.gaiaframework.gaia.feature.tasks

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import java.util.PriorityQueue
import kotlin.math.abs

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
    val cards = WorkflowWireObstacles(positions.values.map { Rect(it.x, it.y, it.x + NODE_WIDTH, it.y + NODE_HEIGHT) })
    val obstacles = WorkflowWireObstacles(cards.boxes.map { it.inflate(7f) })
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
        arrivalDirection(points)?.let { WorkflowWire(link, points, it) }
    }
}

internal fun arrivalDirection(points: List<Offset>): Offset? {
    val tip = points.lastOrNull() ?: return null
    val previous = points.lastOrNull { it != tip } ?: return null
    val segment = tip - previous
    return segment / segment.getDistance()
}

internal fun wirePoints(
    start: Offset,
    end: Offset,
    direction: Offset,
    cards: WorkflowWireObstacles,
    padded: WorkflowWireObstacles,
): List<Offset> {
    val outside = start + direction * 17f
    val before = end - direction * 17f
    if (cards.clear(start, outside) && cards.clear(before, end)) {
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

internal fun orthogonalRoute(
    start: Offset,
    end: Offset,
    obstacles: WorkflowWireObstacles,
): List<Offset> {
    if (!obstacles.clear(start, start) || !obstacles.clear(end, end)) return emptyList()
    val midX = (start.x + end.x) / 2f
    val midY = (start.y + end.y) / 2f
    val candidates =
        listOf(
            listOf(start, Offset(midX, start.y), Offset(midX, end.y), end),
            listOf(start, Offset(start.x, midY), Offset(end.x, midY), end),
        )
    val simple = candidates.firstOrNull { path -> path.zipWithNext().all { (a, b) -> obstacles.clear(a, b) } }
    if (simple != null) return simple.distinct()
    val corridor = Rect(minOf(start.x, end.x), minOf(start.y, end.y), maxOf(start.x, end.x), maxOf(start.y, end.y)).inflate(NODE_WIDTH)
    val nearby = obstacles.boxes.filter { corridor.overlaps(it) }
    val path = routeAroundCards(start, end, nearby, obstacles)
    return if (path.isNotEmpty() || nearby.size == obstacles.boxes.size) path else routeAroundCards(start, end, obstacles.boxes, obstacles)
}

private fun routeAroundCards(
    start: Offset,
    end: Offset,
    boxes: List<Rect>,
    obstacles: WorkflowWireObstacles,
): List<Offset> {
    val xs = (boxes.flatMap { listOf(it.left, it.right) } + listOf(start.x, end.x)).distinct().sorted()
    val ys = (boxes.flatMap { listOf(it.top, it.bottom) } + listOf(start.y, end.y)).distinct().sorted()

    fun at(cell: Int) = Offset(xs[cell % xs.size], ys[cell / xs.size])
    val first = ys.indexOf(start.y) * xs.size + xs.indexOf(start.x)
    val last = ys.indexOf(end.y) * xs.size + xs.indexOf(end.x)
    val prior = mutableMapOf(first to first)
    val pending =
        PriorityQueue<Int>(
            compareBy<Int> { cell ->
                val point = at(cell)
                abs(point.x - end.x) + abs(point.y - end.y)
            }.thenBy { it },
        )
    pending.add(first)
    while (pending.isNotEmpty() && last !in prior) {
        val current = pending.remove()
        for (next in neighbors(current, xs.size, ys.size)) {
            if (next !in prior && obstacles.clear(at(current), at(next))) {
                prior[next] = current
                pending.add(next)
            }
        }
    }
    if (last !in prior) return emptyList()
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
