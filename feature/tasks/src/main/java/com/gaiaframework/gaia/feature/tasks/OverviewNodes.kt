package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

internal fun GraphNode.positionDuring(drag: Pair<String, GraphPoint>?): GraphPoint = if (drag?.first == id) drag.second else position

internal fun visibleGraphNodes(
    nodes: List<GraphNode>,
    viewport: CanvasViewport,
    width: Float,
    height: Float,
): List<GraphNode> {
    val scale = viewport.scale
    val left = -viewport.origin.x / scale - NODE_WIDTH
    val top = -viewport.origin.y / scale - NODE_HEIGHT
    val right = (width - viewport.origin.x) / scale
    val bottom = (height - viewport.origin.y) / scale
    return nodes.filter { it.position.x in left..right && it.position.y in top..bottom }
}

@Composable
internal fun OverviewNodes(
    diagram: WorkflowDiagram,
    selection: CanvasSelection,
    actions: CanvasNodeActions,
    ink: OverviewPalette,
) {
    val viewport = selection.camera
    val dragging = actions.dragPosition
    val onSelect by rememberUpdatedState(actions.select)
    Canvas(
        Modifier.fillMaxSize().compactDragging(diagram, viewport, actions).pointerInput(diagram, viewport) {
            detectTapGestures { tap ->
                val p = (tap / density - viewport.origin) / viewport.scale
                hitNode(diagram.nodes, p)?.let { onSelect(it.id) }
            }
        },
    ) {
        if (viewport.scale < 0.16f && dragging == null) {
            ink.fitCards.paint(this, viewport, selection.selected, ink.colors)
            return@Canvas
        }
        drawCompactCards(diagram, selection, dragging, ink)
    }
}

@Composable
internal fun rememberOverviewPalette(diagram: WorkflowDiagram): OverviewPalette {
    val colors = MaterialTheme.colorScheme
    return remember(diagram, colors) { OverviewPalette(diagram, colors) }
}

internal class OverviewPalette(
    diagram: WorkflowDiagram,
    val colors: ColorScheme,
) {
    val fitCards by lazy(LazyThreadSafetyMode.NONE) { WorkflowFitCards(diagram) }
    val dark = colors.surface.luminance() < 0.5f
    val paint by lazy(LazyThreadSafetyMode.NONE) {
        android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.onSurface.toArgb()
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
    }
    val titles by lazy(LazyThreadSafetyMode.NONE) { CompactTitles(paint) }
}

private fun DrawScope.drawCompactCards(
    diagram: WorkflowDiagram,
    selection: CanvasSelection,
    dragging: Pair<String, GraphPoint>?,
    ink: OverviewPalette,
) {
    val viewport = selection.camera
    val colors = ink.colors
    val scale = viewport.scale * density
    val card = Size(NODE_WIDTH * scale, NODE_HEIGHT * scale)
    val radius = CornerRadius(8f * scale)
    ink.paint.textSize = 9.dp.toPx()
    val visible = Rect(-card.width, -card.height, size.width, size.height)
    val origin = viewport.origin * density
    for (node in diagram.nodes) {
        val point = node.positionDuring(dragging)
        val at = origin + Offset(point.x, point.y) * scale
        if (at !in visible) continue
        val active = node.id == selection.selected
        val tint = nodeTint(node.kind, ink.dark)
        drawRoundRect(if (active) colors.secondaryContainer else colors.surface, at, card, radius)
        drawRoundRect(
            if (active) colors.primary else colors.outline,
            at,
            card,
            radius,
            style = Stroke(if (active) 1.6.dp.toPx() else 0.6.dp.toPx()),
        )
        val margin = 5f * scale
        val left = at.x + margin
        drawLine(
            tint,
            Offset(left, at.y + margin),
            Offset(left, at.y + card.height - margin),
            strokeWidth = maxOf(0.7.dp.toPx(), 3f * scale),
        )
        if (card.width >= 32.dp.toPx() && card.height >= 14.dp.toPx()) {
            val textLeft = left + maxOf(2.dp.toPx(), 4f * scale)
            val width = ((at.x + card.width - margin - textLeft).toInt() / 3) * 3
            drawIntoCanvas {
                ink.titles.draw(it.nativeCanvas, node, Rect(textLeft, at.y, textLeft + width, at.y + card.height))
            }
        }
    }
}

@Composable
private fun Modifier.compactDragging(
    diagram: WorkflowDiagram,
    viewport: CanvasViewport,
    actions: CanvasNodeActions,
): Modifier {
    val latest by rememberUpdatedState(actions)
    if (actions.move == null) return this
    return pointerInput(diagram, viewport) {
        var active: GraphNode? = null
        var point = GraphPoint(0f, 0f)
        detectDragGesturesAfterLongPress(
            onDragStart = { touch ->
                active = hitNode(diagram.nodes, (touch / density - viewport.origin) / viewport.scale)?.takeIf { it.groupSize == null }
                active?.let {
                    point = it.position
                    latest.selectForMove(it.id)
                }
            },
            onDragEnd = {
                active?.let { latest.move?.invoke(it.id, point) }
                latest.preview(null)
            },
            onDragCancel = { latest.preview(null) },
        ) { change, delta ->
            active?.let {
                change.consume()
                val world = delta / (density * viewport.scale)
                point = GraphPoint(point.x + world.x, point.y + world.y)
                latest.preview(it.id to point)
            }
        }
    }
}

private fun hitNode(
    nodes: List<GraphNode>,
    point: Offset,
): GraphNode? =
    nodes.lastOrNull {
        point.x in it.position.x..(it.position.x + NODE_WIDTH) &&
            point.y in it.position.y..(it.position.y + NODE_HEIGHT)
    }

internal class CompactTitles(
    private val paint: android.text.TextPaint,
) {
    private val cache = android.util.LruCache<Pair<String, Int>, List<String>>(1024)

    fun draw(
        canvas: android.graphics.Canvas,
        node: GraphNode,
        bounds: Rect,
    ) {
        val width = bounds.width.toInt()
        val line = paint.descent() - paint.ascent()
        val twoLines = bounds.height >= 2.4f * line
        val key = node.id to if (twoLines) width else -width
        val words = cache.get(key) ?: lines(node.label, width, twoLines).also { cache.put(key, it) }
        var y = bounds.center.y - words.size * line / 2 - paint.ascent()
        for (word in words) {
            canvas.drawText(word, bounds.left, y, paint)
            y += line
        }
    }

    private fun lines(
        label: String,
        width: Int,
        twoLines: Boolean,
    ): List<String> {
        val count = paint.breakText(label, true, width.toFloat(), null)
        if (count >= label.length) return listOf(label)
        if (!twoLines) return listOf(shorten(label, width))
        val split = label.lastIndexOf(' ', count).takeIf { it > 0 } ?: count
        val remainder = label.drop(split).trimStart()
        val lastPart = remainder.substringAfterLast(" · ", "")
        val tail = if (lastPart.isNotEmpty() && paint.measureText(remainder) > width) "… " + lastPart else remainder
        return listOf(label.take(split).trimEnd(), shorten(tail, width))
    }

    private fun shorten(
        text: String,
        width: Int,
    ): String =
        android.text.TextUtils
            .ellipsize(text, paint, width.toFloat(), android.text.TextUtils.TruncateAt.MIDDLE)
            .toString()
}
