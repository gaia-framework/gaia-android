package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal const val NODE_WIDTH = 160f
internal const val NODE_HEIGHT = 72f

internal data class CanvasSelection(
    val selected: String?,
    val focus: WorkflowFocus?,
    val camera: CanvasViewport,
    val selectForMove: (String) -> Unit,
)

internal class CanvasViewport(
    initialOrigin: Offset = Offset(22f, 22f),
) {
    var scale by mutableFloatStateOf(1f)
        private set
    var origin by mutableStateOf(initialOrigin)
        private set

    var size = Offset.Zero
        private set
    private var autoFit = true
    private var focused: WorkflowFocus? = null
    var fitSerial by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    fun requestFit() {
        autoFit = true
        fitSerial++
    }

    fun resize(
        nodes: List<GraphNode>,
        width: Float,
        height: Float,
    ) {
        val newSize = Offset(width, height)
        if (autoFit) fit(nodes, width, height) else origin += (newSize - size) / 2f
        size = newSize
    }

    fun reveal(
        request: WorkflowFocus?,
        nodes: List<GraphNode>,
        width: Float,
        height: Float,
    ) {
        if (request == focused) return
        focused = request
        nodes.find { it.id == request?.id }?.let { center(it.position, width, height) }
    }

    fun transform(
        focus: Offset,
        pan: Offset,
        zoom: Float,
    ) {
        autoFit = false
        val next = (scale * zoom).coerceIn(0.01f, 3f)
        origin = focus - (focus - origin) * (next / scale) + pan
        scale = next
    }

    fun fit(
        nodes: List<GraphNode>,
        width: Float,
        height: Float,
    ) {
        if (nodes.isEmpty() || width <= 0f || height <= 0f) return
        autoFit = true
        val left = nodes.minOf { it.position.x }
        val top = nodes.minOf { it.position.y }
        val spanX = nodes.maxOf { it.position.x } - left + NODE_WIDTH
        val spanY = nodes.maxOf { it.position.y } - top + NODE_HEIGHT
        scale = minOf((width - 32f) / spanX, (height - 32f) / spanY).coerceIn(0.01f, 1.25f)
        origin = Offset((width - spanX * scale) / 2 - left * scale, (height - spanY * scale) / 2 - top * scale)
    }

    fun center(
        point: GraphPoint,
        width: Float,
        height: Float,
    ) {
        autoFit = false
        scale = scale.coerceAtLeast(1f)
        origin = Offset(width / 2f, height / 2f) - Offset(point.x + NODE_WIDTH / 2f, point.y + NODE_HEIGHT / 2f) * scale
    }

    fun project(point: GraphPoint): Offset = origin + Offset(point.x, point.y) * scale
}

@Composable
internal fun WorkflowCanvas(
    diagram: WorkflowDiagram,
    selection: CanvasSelection,
    select: (String) -> Unit,
    move: ((String, GraphPoint) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val (selected, focus, viewport) = selection
    val density = LocalDensity.current.density
    var dragging by remember { mutableStateOf<Pair<String, GraphPoint>?>(null) }
    Column(modifier.workflowCanvasSurface(), horizontalAlignment = Alignment.End) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val width = maxWidth.value
            val height = maxHeight.value
            val onMove by rememberUpdatedState(move)
            androidx.compose.runtime.LaunchedEffect(width, height, viewport.fitSerial, diagram.nodes.map { it.id }) {
                viewport.resize(diagram.nodes, width, height)
            }
            androidx.compose.runtime.LaunchedEffect(focus) { viewport.reveal(focus, diagram.nodes, width, height) }
            Box(
                Modifier.fillMaxSize().clipToBounds().mouseNavigation(viewport, density).pointerInput(viewport, density) {
                    detectTransformGestures { centroid, delta, scale, _ -> viewport.transform(centroid / density, delta / density, scale) }
                },
            ) {
                val actions = CanvasNodeActions(select, selection.selectForMove, onMove, dragging) { dragging = it }
                val overview by remember(diagram, viewport) {
                    androidx.compose.runtime.derivedStateOf { viewport.scale < DETAILED_SCALE }
                }
                val wires = rememberWireShapes(diagram, dragging, selected)
                if (diagram.nodes.size > 64 && !overview) {
                    RetainedWorkflowCanvas(
                        diagram,
                        wires,
                        selection,
                        actions,
                        androidx.compose.ui.geometry
                            .Size(width, height),
                    )
                } else {
                    WorkflowWires(wires, viewport, selected)
                    if (diagram.nodes.size > 64) {
                        OverviewNodes(diagram, selection, dragging, actions)
                    } else {
                        val visible by remember(diagram, viewport, width, height) {
                            androidx.compose.runtime.derivedStateOf { visibleGraphNodes(diagram.nodes, viewport, width, height) }
                        }
                        PositionedGraphCards(visible, diagram, selection, actions, Modifier.scaled(viewport))
                    }
                }
            }
        }
        CanvasNavigation(Modifier, selection, diagram.nodes)
    }
}

@Composable
internal fun PositionedGraphCards(
    nodes: List<GraphNode>,
    diagram: WorkflowDiagram,
    selection: CanvasSelection,
    actions: CanvasNodeActions,
    cardScale: Modifier = Modifier,
) {
    val viewport = selection.camera
    val selected = selection.selected
    val entry = diagram.entry
    val density = LocalDensity.current.density
    nodes.forEach { node ->
        androidx.compose.runtime.key(node.id) {
            val position = node.positionDuring(actions.dragPosition)
            val offset =
                Modifier.offset {
                    val screen = viewport.project(position)
                    IntOffset((screen.x * density).roundToInt(), (screen.y * density).roundToInt())
                }
            val placement = offset.then(cardScale).canvasNodeInput(node, density, actions)
            GraphCard(node, selected == node.id, entry == node.id, placement) { actions.select(node.id) }
        }
    }
}

@Composable
private fun CanvasNavigation(
    modifier: Modifier,
    selection: CanvasSelection,
    nodes: List<GraphNode>,
) {
    val viewport = selection.camera
    val active = nodes.find { it.id == selection.selected }
    Surface(modifier.padding(4.dp), shape = RoundedCornerShape(12.dp), tonalElevation = 2.dp) {
        Column(horizontalAlignment = Alignment.End) {
            if (active != null && (active.label.length > 38 || viewport.scale < 0.7f)) {
                Text(
                    active.label,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.widthIn(max = 360.dp).padding(start = 12.dp, top = 8.dp, end = 12.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    ((viewport.scale * 100f).roundToInt()).toString() + "%",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 8.dp),
                )
                TextButton(
                    onClick = { viewport.transform(viewport.size / 2f, Offset.Zero, 0.8f) },
                    modifier =
                        Modifier.semantics {
                            contentDescription =
                                "Zoom out"
                        },
                ) { Text("−") }
                TextButton(onClick = { viewport.fit(nodes, viewport.size.x, viewport.size.y) }) { Text("Fit") }
                TextButton(
                    onClick = { active?.let { viewport.center(it.position, viewport.size.x, viewport.size.y) } },
                    enabled = active != null,
                ) { Text("Focus") }
                TextButton(
                    onClick = { viewport.transform(viewport.size / 2f, Offset.Zero, 1.25f) },
                    modifier =
                        Modifier.semantics {
                            contentDescription =
                                "Zoom in"
                        },
                ) { Text("+") }
            }
        }
    }
}

private fun Modifier.scaled(viewport: CanvasViewport): Modifier =
    graphicsLayer {
        scaleX = viewport.scale
        scaleY = viewport.scale
        transformOrigin = TransformOrigin(0f, 0f)
    }

@Composable
private fun Modifier.workflowCanvasSurface(): Modifier =
    clipToBounds()
        .background(MaterialTheme.colorScheme.surfaceContainerLow)
        .semantics { contentDescription = "Workflow canvas" }
