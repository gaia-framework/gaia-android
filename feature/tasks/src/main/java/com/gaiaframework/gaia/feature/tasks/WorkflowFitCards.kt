package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/** Geometry for the scale at which a title physically falls below one text line. */
internal class WorkflowFitCards(
    diagram: WorkflowDiagram,
) {
    private val shells = Path()
    private val rails = mutableMapOf<String, Path>()
    private val cards =
        diagram.nodes.associate { node ->
            val x = node.position.x
            val y = node.position.y
            val shell = RoundRect(Rect(x, y, x + NODE_WIDTH, y + NODE_HEIGHT), CornerRadius(8f))
            shells.addRoundRect(shell)
            val path = rails.getOrPut(node.kind) { Path() }
            path.moveTo(x + 5f, y + 5f)
            path.lineTo(x + 5f, y + NODE_HEIGHT - 5f)
            node.id to shell
        }

    fun paint(
        scope: DrawScope,
        viewport: CanvasViewport,
        selected: String?,
        colors: ColorScheme,
    ) = with(scope) {
        val scale = viewport.scale * density
        val origin = viewport.origin * density
        val dark = colors.surface.luminance() < 0.5f
        withTransform({
            translate(origin.x, origin.y)
            scale(scale, scale, Offset.Zero)
        }) {
            drawPath(shells, colors.surface)
            drawPath(shells, colors.outline, style = Stroke(0.6.dp.toPx() / scale))
            for ((kind, path) in rails) {
                drawPath(path, nodeTint(kind, dark), style = Stroke(maxOf(0.7.dp.toPx() / scale, 3f)))
            }
            cards[selected]?.let { shape ->
                drawRoundRect(colors.secondaryContainer, Offset(shape.left, shape.top), Size(NODE_WIDTH, NODE_HEIGHT), CornerRadius(8f))
                drawRoundRect(
                    colors.primary,
                    Offset(shape.left, shape.top),
                    Size(NODE_WIDTH, NODE_HEIGHT),
                    CornerRadius(8f),
                    style = Stroke(1.6.dp.toPx() / scale),
                )
            }
        }
    }
}
