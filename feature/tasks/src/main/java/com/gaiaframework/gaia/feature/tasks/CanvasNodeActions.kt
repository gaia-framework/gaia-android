package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics

internal class CanvasNodeActions(
    val select: (String) -> Unit,
    val selectForMove: (String) -> Unit,
    val move: ((String, GraphPoint) -> Unit)?,
    val dragPosition: Pair<String, GraphPoint>?,
    val preview: (Pair<String, GraphPoint>?) -> Unit,
)

private val directions =
    mapOf(
        Key.DirectionLeft to GraphPoint(-16f, 0f),
        Key.DirectionRight to GraphPoint(16f, 0f),
        Key.DirectionUp to GraphPoint(0f, -16f),
        Key.DirectionDown to GraphPoint(0f, 16f),
    )

@Composable
internal fun Modifier.canvasNodeInput(
    node: GraphNode,
    density: Float,
    actions: CanvasNodeActions,
): Modifier {
    if (actions.move == null || node.groupSize != null) return this
    val latest by rememberUpdatedState(actions)

    fun nudge(delta: GraphPoint): Boolean {
        latest.selectForMove(node.id)
        latest.move?.invoke(node.id, GraphPoint(node.position.x + delta.x, node.position.y + delta.y))
        return true
    }
    return onPreviewKeyEvent { event ->
        event.type == KeyEventType.KeyDown && directions[event.key]?.let(::nudge) == true
    }.semantics {
        customActions =
            listOf("Move left", "Move right", "Move up", "Move down").zip(directions.values).map { (label, delta) ->
                CustomAccessibilityAction(label) { nudge(delta) }
            }
    }.pointerInput(node.id, node.position, density) {
        var position = node.position
        detectDragGesturesAfterLongPress(
            onDragStart = {
                position = node.position
                latest.selectForMove(node.id)
            },
            onDragEnd = {
                latest.move?.invoke(node.id, position)
                latest.preview(null)
            },
            onDragCancel = { latest.preview(null) },
        ) { change, delta ->
            change.consume()
            position = GraphPoint(position.x + delta.x / density, position.y + delta.y / density)
            latest.preview(node.id to position)
        }
    }
}
