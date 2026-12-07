package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.roundToInt

private const val WINDOW_TILE = 128f
private const val WINDOW_STRIDE = 2f * WINDOW_TILE
internal const val DETAILED_SCALE = 0.7f

internal data class WorkflowRenderWindow(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    fun translation(viewport: CanvasViewport) = viewport.origin + Offset(left, top) * viewport.scale

    companion object {
        fun forCamera(
            viewport: CanvasViewport,
            width: Float,
            height: Float,
        ): WorkflowRenderWindow {
            val center = (Offset(width, height) / 2f - viewport.origin) / viewport.scale
            // Snapping can move the center by half a stride. Reserve that margin on both sides.
            val spanX = ceil(width / (WINDOW_TILE * DETAILED_SCALE)) * WINDOW_TILE + WINDOW_STRIDE
            val spanY = ceil(height / (WINDOW_TILE * DETAILED_SCALE)) * WINDOW_TILE + WINDOW_STRIDE
            return WorkflowRenderWindow(
                round(center.x / WINDOW_STRIDE) * WINDOW_STRIDE - spanX / 2f,
                round(center.y / WINDOW_STRIDE) * WINDOW_STRIDE - spanY / 2f,
                spanX,
                spanY,
            )
        }
    }
}

/** Keep one padded neighborhood in display-list coordinates while Android transforms its existing render nodes. */
@Composable
internal fun RetainedWorkflowCanvas(
    diagram: WorkflowDiagram,
    selection: CanvasSelection,
    dragging: Pair<String, GraphPoint>?,
    actions: CanvasNodeActions,
    screen: androidx.compose.ui.geometry.Size,
) {
    val camera = selection.camera
    val window by remember(camera, screen) {
        derivedStateOf { WorkflowRenderWindow.forCamera(camera, screen.width, screen.height) }
    }
    val basis = remember(window) { CanvasViewport(Offset(-window.left, -window.top)) }
    val visible = remember(diagram, window) { visibleGraphNodes(diagram.nodes, basis, window.width, window.height) }
    Layout(content = {
        Box(
            Modifier.graphicsLayer {
                val shift = window.translation(camera) * density
                translationX = shift.x
                translationY = shift.y
                scaleX = camera.scale
                scaleY = camera.scale
                transformOrigin = TransformOrigin(0f, 0f)
                clip = true
            },
        ) {
            WorkflowWires(diagram, basis, dragging, selection.selected)
            PositionedGraphCards(visible, diagram, selection.copy(camera = basis), dragging, actions)
        }
    }) { children, constraints ->
        val scene =
            children.single().measure(
                Constraints.fixed((window.width * density).roundToInt(), (window.height * density).roundToInt()),
            )
        layout(constraints.maxWidth, constraints.maxHeight) { scene.place(0, 0) }
    }
}
