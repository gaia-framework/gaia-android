package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

@Composable
internal fun rememberWireShapes(
    diagram: WorkflowDiagram,
    dragging: Pair<String, GraphPoint>?,
    selected: String?,
): WireShapes {
    val wires = rememberRoutedWires(diagram, dragging)
    val branching = remember(diagram, selected) { selected != null && diagram.links.count { it.from == selected } > 1 }
    return remember(wires, selected, branching) {
        val background = Path()
        val highlight = Path()
        val paths =
            wires.sortedBy { selected == it.link.from || selected == it.link.to }.map { wire ->
                val path = wirePath(wire)
                if (selected == wire.link.from || selected == wire.link.to) highlight.addPath(path) else background.addPath(path)
                Triple(wire, path, path.getBounds().inflate(1f))
            }
        val outgoing = if (branching) wires.filter { it.link.from == selected } else emptyList()
        WireShapes(paths, background to highlight, outgoing)
    }
}

@Composable
internal fun WorkflowWires(
    shapes: WireShapes,
    viewport: CanvasViewport,
    selected: String?,
) {
    val colors = MaterialTheme.colorScheme
    val text = rememberTextMeasurer()
    Canvas(Modifier.fillMaxSize()) {
        val scale = viewport.scale * density
        val origin = viewport.origin * density
        val bounds =
            androidx.compose.ui.geometry
                .Rect(
                    -origin.x / scale,
                    -origin.y / scale,
                    (size.width - origin.x) / scale,
                    (size.height - origin.y) / scale,
                ).inflate(8f / scale)
        drawCameraPaths(shapes, WireCamera(scale, origin, bounds), selected, colors)
        if (viewport.scale >= 0.45f && shapes.outcomes.isNotEmpty()) {
            val topPort = shapes.outcomes.minOf { it.points.first().y }
            shapes.outcomes.forEach { wire ->
                val below = wire.points.first().y > topPort
                val points = wire.points.map { origin + it * scale }
                outcomeLabel(points, wire.link.outcome, text, colors, below)
            }
        }
    }
}

internal class WireShapes(
    val paths: List<Triple<WorkflowWire, Path, Rect>>,
    val fit: Pair<Path, Path>,
    val outcomes: List<WorkflowWire>,
)

private data class WireCamera(
    val scale: Float,
    val origin: Offset,
    val bounds: Rect,
)

private fun DrawScope.drawCameraPaths(
    shapes: WireShapes,
    camera: WireCamera,
    selected: String?,
    palette: androidx.compose.material3.ColorScheme,
) {
    val (scale, origin, _) = camera
    drawContext.transform.translate(origin.x, origin.y)
    drawContext.transform.scale(scale, scale, Offset.Zero)
    if (scale / density < 0.16f && shapes.paths.size > 64) {
        drawPath(shapes.fit.first, palette.outline, style = Stroke(0.6.dp.toPx() / scale))
        drawPath(shapes.fit.second, palette.primary, style = Stroke(2.3.dp.toPx() / scale))
    } else {
        drawIndividualWires(shapes, camera, selected, palette)
    }
    drawContext.transform.scale(1f / scale, 1f / scale, Offset.Zero)
    drawContext.transform.translate(-origin.x, -origin.y)
}

private fun DrawScope.drawIndividualWires(
    shapes: WireShapes,
    camera: WireCamera,
    selected: String?,
    palette: androidx.compose.material3.ColorScheme,
) {
    val (scale, _, bounds) = camera
    for ((wire, path, extent) in shapes.paths) {
        if (!extent.overlaps(bounds)) continue
        val active = selected == wire.link.from || selected == wire.link.to
        val ink = if (active) palette.primary else palette.outline
        val width = if (active) 2.3.dp.toPx() else minOf(1.4.dp.toPx(), maxOf(0.6.dp.toPx(), 2.5f * scale))
        drawPath(path, ink, style = Stroke(width = width / scale, join = StrokeJoin.Round))
        if (scale / density > 0.16f) arrowHead(wire, ink, 5.dp.toPx() / scale)
    }
}

@Composable
private fun rememberRoutedWires(
    diagram: WorkflowDiagram,
    dragging: Pair<String, GraphPoint>?,
): List<WorkflowWire> {
    val drag by rememberUpdatedState(dragging)
    return key(diagram) {
        produceState<List<WorkflowWire>>(initialValue = emptyList()) {
            val stable = withContext(Dispatchers.Default) { workflowWires(diagram, null) }
            snapshotFlow { drag }.conflate().collect { position ->
                value = if (position == null) stable else withContext(Dispatchers.Default) { draggedWires(diagram, stable, position) }
            }
        }.value
    }
}

private fun draggedWires(
    diagram: WorkflowDiagram,
    stable: List<WorkflowWire>,
    drag: Pair<String, GraphPoint>?,
): List<WorkflowWire> {
    if (drag == null) return stable
    val fixed = stable.filterNot { it.link.from == drag.first || it.link.to == drag.first }
    val moving = diagram.links.filter { it.from == drag.first || it.to == drag.first }
    return fixed + workflowWires(diagram, drag, moving)
}

private fun wirePath(wire: WorkflowWire) =
    Path().apply {
        moveTo(wire.points.first().x, wire.points.first().y)
        for (point in wire.points.drop(1)) lineTo(point.x, point.y)
    }

private fun DrawScope.arrowHead(
    wire: WorkflowWire,
    ink: Color,
    depth: Float,
) {
    val tip = wire.points.last()
    val base = tip - wire.direction * depth
    val side = Offset(-wire.direction.y, wire.direction.x) * (depth / 1.5f)
    drawPath(
        Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(base.x + side.x, base.y + side.y)
            lineTo(base.x - side.x, base.y - side.y)
            close()
        },
        ink,
    )
}

private fun DrawScope.outcomeLabel(
    points: List<Offset>,
    outcome: String,
    measurer: TextMeasurer,
    palette: androidx.compose.material3.ColorScheme,
    below: Boolean,
) {
    val label = measurer.measure(outcome, TextStyle(color = palette.onSurface, fontSize = 11.sp))
    val segment =
        points.zipWithNext().firstOrNull { (a, b) ->
            a.y == b.y && kotlin.math.abs(a.x - b.x) > label.size.width + 8.dp.toPx()
        } ?: return
    val center = (segment.first + segment.second) / 2f
    val y = if (below) center.y + 2.dp.toPx() else center.y - label.size.height - 2.dp.toPx()
    val position = Offset(center.x - label.size.width / 2f, y)
    drawRect(
        palette.surfaceContainerLow,
        position,
        androidx.compose.ui.geometry
            .Size(label.size.width.toFloat(), label.size.height.toFloat()),
    )
    drawText(label, topLeft = position)
}
