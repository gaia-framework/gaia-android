package com.gaiaframework.gaia.feature.tasks

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput

internal fun Modifier.mouseNavigation(
    viewport: CanvasViewport,
    density: Float,
) = pointerInput(viewport, density) {
    awaitPointerEventScope {
        var dragging = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pointer = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
            dragging = navigateMouse(viewport, density, event, pointer, dragging)
        }
    }
}

internal data class EdgePorts(
    val start: Offset,
    val end: Offset,
    val direction: Offset,
)

internal fun edgePorts(
    from: Offset,
    to: Offset,
    width: Float,
    height: Float,
    axis: WorkflowOrientation? = null,
): EdgePorts {
    val delta = to - from
    val center = Offset(width / 2f, height / 2f)
    val across =
        when (axis) {
            WorkflowOrientation.Across -> kotlin.math.abs(delta.x) >= width
            WorkflowOrientation.Down -> kotlin.math.abs(delta.y) < height
            null -> kotlin.math.abs(delta.x) / width >= kotlin.math.abs(delta.y) / height
        }
    val side =
        if (across) {
            Offset(if (delta.x >= 0f) 1f else -1f, 0f)
        } else {
            Offset(0f, if (delta.y >= 0f) 1f else -1f)
        }
    val rim = Offset(side.x * center.x, side.y * center.y)
    return EdgePorts(from + center + rim, to + center - rim, side)
}

private fun navigateMouse(
    viewport: CanvasViewport,
    density: Float,
    event: androidx.compose.ui.input.pointer.PointerEvent,
    pointer: androidx.compose.ui.input.pointer.PointerInputChange,
    dragging: Boolean,
): Boolean {
    val pan = event.buttons.isSecondaryPressed || event.buttons.isTertiaryPressed
    if (event.type == PointerEventType.Scroll) {
        val zoom = kotlin.math.exp((-pointer.scrollDelta.y * 0.14f).coerceIn(-1f, 1f))
        viewport.transform(pointer.position / density, Offset.Zero, zoom)
        pointer.consume()
    } else if (pan || dragging) {
        if (pan && dragging) viewport.transform(pointer.position / density, (pointer.position - pointer.previousPosition) / density, 1f)
        pointer.consume()
    }
    return pan
}
