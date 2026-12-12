package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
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

// Leaves at least 16 dp of travel at the point where detailed cards appear.
private const val PAN_MARGIN = 24f

internal const val DETAILED_SCALE = 0.7f

internal data class WorkflowRenderWindow(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    fun translation(viewport: CanvasViewport) = viewport.origin + Offset(left, top) * viewport.scale

    // A snapped tile boundary can lie directly under a selected step. Keep the existing layer
    // until the viewport reaches its outer edge, even when a gesture crosses the boundary repeatedly.
    fun covers(viewport: CanvasViewport): Boolean {
        val start = translation(viewport)
        val end = start + Offset(width, height) * viewport.scale
        return start.x <= 0f && start.y <= 0f && end.x >= viewport.size.x && end.y >= viewport.size.y
    }

    companion object {
        // At the lowest detail zoom a viewport can fill an exact number of tiles. Even
        // after snapping by half a stride, leave room to reverse a pan without rebuilding.
        private fun windowSpan(viewportSpan: Float): Float {
            val padded = viewportSpan / DETAILED_SCALE + 2f * PAN_MARGIN
            return ceil(padded / WINDOW_TILE) * WINDOW_TILE + WINDOW_STRIDE
        }

        fun forCamera(
            viewport: CanvasViewport,
            width: Float,
            height: Float,
        ): WorkflowRenderWindow {
            val center = (Offset(width, height) / 2f - viewport.origin) / viewport.scale
            val spanX = windowSpan(width)
            val spanY = windowSpan(height)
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
    wires: WireShapes,
    selection: CanvasSelection,
    actions: CanvasNodeActions,
) {
    val camera = selection.camera
    val window = camera.retainedWindow ?: return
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
            WorkflowWires(wires, basis, selection.selected)
            PositionedGraphCards(visible, diagram, selection.copy(camera = basis), actions)
        }
    }) { children, constraints ->
        val scene =
            children.single().measure(
                Constraints.fixed((window.width * density).roundToInt(), (window.height * density).roundToInt()),
            )
        layout(constraints.maxWidth, constraints.maxHeight) { scene.place(0, 0) }
    }
}
