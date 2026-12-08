package com.gaiaframework.gaia.feature.tasks

internal fun workflowPositions(
    ids: List<String>,
    links: List<GraphLink>,
    entry: String,
): Map<String, GraphPoint> {
    val outgoing = links.groupBy { it.from }.mapValues { (_, edges) -> edges.map { it.to }.distinct() }
    val degree = ids.associateWith { 0 }.toMutableMap()
    outgoing
        .filterKeys { it in degree }
        .values
        .flatten()
        .forEach { id -> degree.computeIfPresent(id) { _, count -> count + 1 } }
    val pending = ArrayDeque(ids.filter { degree[it] == 0 }.sortedBy { it != entry })
    val ranks = mutableMapOf<String, Int>()
    val ordered = mutableSetOf<String>()
    while (pending.isNotEmpty()) {
        val id = pending.removeFirst()
        ordered.add(id)
        for (target in outgoing[id].orEmpty()) {
            val remaining = degree.computeIfPresent(target) { _, count -> count - 1 } ?: continue
            ranks[target] = maxOf(ranks.getOrDefault(target, 0), ranks.getOrDefault(id, 0) + 1)
            if (remaining == 0) pending.addLast(target)
        }
    }
    ordered.addAll(ids)
    return positionColumns(ordered.groupBy { ranks[it] ?: 0 })
}

private fun positionColumns(columns: Map<Int, List<String>>): Map<String, GraphPoint> {
    val depth = columns.values.maxOfOrNull { it.size } ?: 0
    val positions = mutableMapOf<String, GraphPoint>()
    for ((column, members) in columns) {
        members.forEachIndexed { index, id ->
            positions[id] = GraphPoint(column * 250f, (index + (depth - members.size) / 2f) * 132f)
        }
    }
    return positions
}
