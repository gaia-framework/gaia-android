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
import androidx.compose.runtime.key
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal const val NODE_WIDTH = 160f
internal const val NODE_HEIGHT = 72f
private const val DEFAULT_MIN_ZOOM = 0.01f

internal data class CanvasSelection(
    val selected: String?,
    val focus: WorkflowFocus?,
    val camera: CanvasViewport,
    val immersive: Boolean,
    val connecting: Boolean,
    val selectForMove: (String) -> Unit,
)

internal data class CanvasPanel(
    val height: Float,
    val immersive: Boolean = false,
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
    var retainedWindow by mutableStateOf<WorkflowRenderWindow?>(null)
        private set
    private var panel = CanvasPanel(0f)
    private var autoFit = true
    private var minimumZoom = DEFAULT_MIN_ZOOM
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
        initialStep: String,
        panel: CanvasPanel = CanvasPanel(height),
    ) {
        if (width <= 0f || height <= 0f) return
        val newSize = Offset(width, height)
        val panelResized = this.panel != panel || width != size.x
        if (this.panel.immersive != panel.immersive && size != Offset.Zero) autoFit = false
        this.panel = panel
        if (autoFit) {
            fitOnResize(nodes, newSize, initialStep)
        } else if (panelResized) {
            // Recenter when the panel itself resizes. A wrapping caption only
            // changes the space below the graph, so keep the pointer anchored.
            origin += (newSize - size) / 2f
        }
        size = newSize
        retainedWindow = if (nodes.size > 64) WorkflowRenderWindow.forCamera(this, width, height) else null
    }

    private fun fitOnResize(
        nodes: List<GraphNode>,
        newSize: Offset,
        initialStep: String,
    ) {
        fit(nodes, newSize.x, newSize.y)
        // A large tree can fit at 1%. Begin at a readable step and keep explicit Fit available.
        if (size == Offset.Zero && scale < 0.35f) {
            nodes.find { it.id == initialStep }?.let { center(it.position, newSize.x, newSize.y) }
        }
    }

    fun beginStepMove() {
        autoFit = false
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
        val previous = scale
        val next = (previous * zoom).coerceIn(minimumZoom, 3f)
        if (previous == next) {
            if (pan == Offset.Zero) return
            origin += pan
        } else {
            origin = focus - (focus - origin) * (next / previous) + pan
            scale = next
        }
        refreshWindow()
    }

    fun fit(
        nodes: List<GraphNode>,
        width: Float,
        height: Float,
        connecting: Boolean = false,
    ) {
        if (nodes.isEmpty() || width <= 0f || height <= 0f) return
        autoFit = true
        val left = nodes.minOf { it.position.x }
        val top = nodes.minOf { it.position.y }
        val spanX = nodes.maxOf { it.position.x } - left + NODE_WIDTH
        val spanY = nodes.maxOf { it.position.y } - top + NODE_HEIGHT
        // Long chains and deep trees can need less than 1% in the embedded canvas.
        val horizontal = (width - minOf(32f, width / 2f)) / spanX
        // Fit between the two floating palettes, leaving the entire canvas pannable.
        val clearance = fitClearance(connecting)
        val maximumInset = if (panel.immersive) height * 0.85f else height / 2f
        val vertical = (height - minOf(clearance, maximumInset)) / spanY
        scale = minOf(horizontal, vertical).coerceIn(0.0001f, 1.25f)
        minimumZoom = minOf(DEFAULT_MIN_ZOOM, scale)
        origin = Offset((width - spanX * scale) / 2 - left * scale, (height - spanY * scale) / 2 - top * scale)
        refreshWindow()
    }

    private fun fitClearance(connecting: Boolean): Float =
        when {
            !panel.immersive -> 32f
            connecting -> 248f
            else -> 144f
        }

    fun center(
        point: GraphPoint,
        width: Float,
        height: Float,
    ) {
        autoFit = false
        scale = scale.coerceAtLeast(1f)
        origin = Offset(width / 2f, height / 2f) - Offset(point.x + NODE_WIDTH / 2f, point.y + NODE_HEIGHT / 2f) * scale
        refreshWindow()
    }

    private fun refreshWindow() {
        val current = retainedWindow ?: return
        if (scale >= DETAILED_SCALE && !current.covers(this)) {
            retainedWindow = WorkflowRenderWindow.forCamera(this, size.x, size.y)
        }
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
    val immersive = selection.immersive
    val density = LocalDensity.current.density
    var dragging by remember { mutableStateOf<Pair<String, GraphPoint>?>(null) }
    var panelHeight by remember(viewport) { mutableFloatStateOf(0f) }
    Column(
        modifier.workflowCanvasSurface().onSizeChanged { panelHeight = it.height / density },
        horizontalAlignment = Alignment.End,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val width = maxWidth.value
            val height = maxHeight.value
            val onMove by rememberUpdatedState(move)
            val stepIds = remember(diagram.nodes) { diagram.nodes.map { it.id } }
            androidx.compose.runtime.LaunchedEffect(width, height, viewport.fitSerial, stepIds, immersive) {
                viewport.resize(diagram.nodes, width, height, selected ?: diagram.entry, CanvasPanel(panelHeight, immersive))
            }
            androidx.compose.runtime.LaunchedEffect(focus) { viewport.reveal(focus, diagram.nodes, width, height) }
            Box(
                Modifier
                    .fillMaxSize()
                    .testTag("workflow-graph-viewport")
                    .clipToBounds()
                    .mouseNavigation(viewport, density)
                    .pointerInput(viewport, density) {
                        detectTransformGestures { centroid, delta, scale, _ ->
                            viewport.transform(centroid / density, delta / density, scale)
                        }
                    },
            ) {
                val startMove: (String) -> Unit = {
                    viewport.beginStepMove()
                    selection.selectForMove(it)
                }
                val actions = CanvasNodeActions(select, startMove, onMove, dragging) { dragging = it }
                CanvasContents(diagram, selection, actions, width, height)
            }
            if (immersive) ImmersiveNavigation(selection, diagram, Modifier.align(Alignment.BottomEnd))
        }
        if (!immersive) CanvasNavigation(selection, diagram)
    }
}

@Composable
private fun CanvasContents(
    diagram: WorkflowDiagram,
    selection: CanvasSelection,
    actions: CanvasNodeActions,
    width: Float,
    height: Float,
) {
    val viewport = selection.camera
    val selected = selection.selected
    val dragging = actions.dragPosition
    val overview by remember(diagram, viewport) {
        androidx.compose.runtime.derivedStateOf { viewport.scale < DETAILED_SCALE }
    }
    val wires = rememberWireShapes(diagram, dragging, selected)
    // Keep the overview geometry and line breaks across repeated Fit / Focus gestures.
    val palette = rememberOverviewPalette(diagram)
    if (diagram.nodes.size > 64 && !overview) {
        RetainedWorkflowCanvas(diagram, wires, selection, actions)
    } else {
        WorkflowWires(wires, viewport, selected)
        if (diagram.nodes.size > 64) {
            OverviewNodes(diagram, selection, actions, palette)
        } else {
            val visible by remember(diagram, viewport, width, height) {
                androidx.compose.runtime.derivedStateOf { visibleGraphNodes(diagram.nodes, viewport, width, height) }
            }
            PositionedGraphCards(visible, diagram, selection, actions, Modifier.scaled(viewport))
        }
    }
}

@Composable
internal fun PositionedGraphCards(
    nodes: List<GraphNode>,
    diagram: WorkflowDiagram,
    selection: CanvasSelection,
    actions: CanvasNodeActions,
    modifier: Modifier = Modifier,
) {
    // A pan can replace the padded window while most cards are still visible. Read
    // its new coordinates at placement so those cards keep their composition.
    val camera = rememberUpdatedState(selection.camera)
    nodes.forEach { node ->
        key(node.id) {
            val position = node.positionDuring(actions.dragPosition)
            val placement =
                remember(position, modifier) {
                    Modifier
                        .offset {
                            val screen = camera.value.project(position)
                            IntOffset((screen.x * density).roundToInt(), (screen.y * density).roundToInt())
                        }.then(modifier)
                }
            GraphCard(node, node.id == selection.selected, node.id == diagram.entry, placement, actions)
        }
    }
}

@Composable
private fun CanvasNavigation(
    selection: CanvasSelection,
    diagram: WorkflowDiagram,
) {
    val viewport = selection.camera
    val active = diagram.nodes.find { it.id == selection.selected }
    val target = active ?: diagram.nodes.find { it.id == diagram.entry }
    val compact by remember(viewport) { androidx.compose.runtime.derivedStateOf { viewport.scale < DETAILED_SCALE } }
    Surface(Modifier.padding(4.dp), shape = RoundedCornerShape(12.dp), tonalElevation = 2.dp) {
        Column(horizontalAlignment = Alignment.End) {
            if (active != null && (active.label.length > 38 || compact)) {
                Text(
                    active.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.widthIn(max = 360.dp).padding(start = 12.dp, top = 8.dp, end = 12.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                ZoomPercentage(viewport)
                TextButton(
                    onClick = { viewport.transform(viewport.size / 2f, Offset.Zero, 0.8f) },
                    modifier =
                        Modifier.semantics {
                            contentDescription =
                                "Zoom out"
                        },
                ) { Text("−") }
                TextButton(onClick = { viewport.fit(diagram.nodes, viewport.size.x, viewport.size.y) }) { Text("Fit") }
                TextButton(
                    onClick = { target?.let { viewport.center(it.position, viewport.size.x, viewport.size.y) } },
                    enabled = target != null,
                ) { Text(if (active == null) "Entry" else "Focus") }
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

@Composable
internal fun ZoomPercentage(viewport: CanvasViewport) {
    val percent by remember(viewport) { androidx.compose.runtime.derivedStateOf { (viewport.scale * 100f).roundToInt() } }
    Text(
        if (percent == 0) "<1%" else "$percent%",
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(start = 8.dp).widthIn(min = 34.dp),
    )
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
