package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

@Composable
internal fun WorkflowStudio(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    val direction =
        if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <
            600
        ) {
            WorkflowOrientation.Down
        } else {
            WorkflowOrientation.Across
        }
    val data = remember(state.draft, direction) { readDiagram(state.draft, direction) } ?: return
    WorkflowBoard(state, model, data.first, data.second)
}

@Composable
private fun WorkflowBoard(
    state: WorkflowsState,
    model: WorkflowsViewModel,
    graph: JsonObject,
    diagram: WorkflowDiagram,
) {
    var selected by rememberSaveable(state.selected?.id) { mutableStateOf<String?>(null) }
    val mode = rememberSaveable { mutableStateOf(StudioMode.Embedded) }
    val editable = state.canEdit && !state.busy
    val fullscreen = mode.value != StudioMode.Embedded
    val camera = remember(state.selected?.id, fullscreen) { CanvasViewport() }
    var localGroups by remember(state.selected?.id) { mutableStateOf(emptyMap<String, Boolean>()) }
    var focus by remember { mutableStateOf<WorkflowFocus?>(null) }
    var focusCounter by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val groups = groupsForDisplay(graph, localGroups)
    val visual = remember(diagram, groups) { groupDiagram(diagram, groups) }
    val toggle: (WorkflowGroup) -> Unit = { group ->
        if (editable) {
            localGroups = localGroups - group.id
            model.editGraph(WorkflowGraphEditor.show(setGroupCollapsed(graph, group.id, !group.collapsed)))
        } else {
            localGroups = localGroups + (group.id to !group.collapsed)
        }
    }
    val documentId = state.selected?.id
    val connection = remember(documentId, editable) { CanvasConnection(documentId) }
    LaunchedEffect(connection, graph) { connection.reconcile(documentId, graph, editable) }
    val pick: (String) -> Unit = { id ->
        connection.complete(documentId, graph, id, editable)?.let { model.editGraph(WorkflowGraphEditor.show(it)) }
        selected = id
    }
    val session = remember(mode, connection) { StudioSession(mode, connection) }
    val choose = session.stepChoice(groups, visual, pick, toggle)
    val moveCard = editableMove(graph, diagram, model, editable, visual)
    val canvasSelection = CanvasSelection(selected, focus, camera, mode.value.immersive, connection.port != null) { selected = it }
    val findStep: (String) -> Unit = { id ->
        localGroups = localGroups + groups.filter { it.collapsed && id in it.nodeIds }.associate { it.id to false }
        pick(id)
        focus = WorkflowFocus(id, ++focusCounter)
    }
    val inspector = StudioSelection(graph, diagram, selected, findStep, editable, rememberStepDraft(graph, selected))
    val tools: @Composable () -> Unit = {
        StudioTools(inspector, groups, connection, mode.value.immersive) { chosen ->
            model.editGraph(WorkflowGraphEditor.show(WorkflowGraphLayout.arrange(graph, chosen)))
            camera.requestFit()
        }
    }
    val inspect: @Composable () -> Unit = {
        StudioInspector(inspector, model, editable, state.capabilities)
        WorkflowGroupControls(groups, toggle)
        GroupAuthoring(documentId, graph, diagram, editable) { model.editGraph(WorkflowGraphEditor.show(it)) }
    }

    val heading: @Composable () -> Unit = { StudioSummary(state.name, inspector, visual, connection, fullscreen) }
    StudioLayout(session, heading, tools, inspect) {
        WorkflowCanvas(visual.diagram, canvasSelection, choose, moveCard, it)
    }
}

@Composable
private fun StudioLayout(
    session: StudioSession,
    heading: @Composable () -> Unit,
    tools: @Composable () -> Unit,
    inspect: @Composable () -> Unit,
    canvas: @Composable (Modifier) -> Unit,
) {
    val mode = session.mode
    DiagramHeader { mode.value = StudioMode.Fullscreen }
    if (mode.value != StudioMode.Embedded) {
        FullscreenStudio(session, heading, canvas, tools, inspect)
    } else {
        heading()
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { tools() }
        canvas(Modifier.fillMaxWidth().height(248.dp))
        inspect()
    }
}

@Composable
private fun SelectedStepHeading(
    diagram: WorkflowDiagram,
    selected: String?,
) {
    val step = remember(diagram, selected) { diagram.nodes.firstOrNull { it.id == selected } } ?: return
    Text("Selected step", style = MaterialTheme.typography.labelMedium)
    Text(step.label, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun DiagramHeader(expand: () -> Unit) {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("Workflow diagram", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = {
            focusManager.clearFocus()
            expand()
        }) { Text("Full screen") }
    }
}

private fun readDiagram(
    raw: String,
    direction: WorkflowOrientation,
): Pair<JsonObject, WorkflowDiagram>? =
    runCatching { WorkflowGraphEditor.parse(raw).let { it to WorkflowGraphLayout.diagram(it, direction) } }.getOrNull()

internal data class StudioSelection(
    val graph: JsonObject,
    val diagram: WorkflowDiagram,
    val selected: String?,
    val select: (String) -> Unit,
    val editable: Boolean,
    val draft: StepDraft?,
)

private fun editableMove(
    graph: JsonObject,
    diagram: WorkflowDiagram,
    model: WorkflowsViewModel,
    editable: Boolean,
    visual: GroupedDiagram,
): (
    (String, GraphPoint) -> Unit
)? {
    if (!editable) return null
    return { id, point ->
        if (id !in visual.groupByCard) model.editGraph(WorkflowGraphEditor.show(WorkflowGraphLayout.move(graph, id, point, diagram)))
    }
}

@Composable
private fun StudioSummary(
    name: String,
    selection: StudioSelection,
    visual: GroupedDiagram,
    connection: CanvasConnection,
    fullscreen: Boolean,
) {
    if (fullscreen) {
        Text(
            name.ifBlank { "Workflow designer" },
            modifier = Modifier.semantics { heading() },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium.copy(lineBreak = LineBreak.Heading),
        )
    }
    GraphCount(selection.diagram, visual.diagram.nodes.count { it.id !in visual.groupByCard })
    connection.port?.let {
        Text("Choose a destination for " + it.second + ".", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun StudioHeader(
    heading: @Composable () -> Unit,
    tools: @Composable () -> Unit,
    inspectorVisible: Boolean,
    toggleInspector: () -> Unit,
    mode: MutableState<StudioMode>,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { heading() }
        IconButton(onClick = { mode.value = StudioMode.Immersive }) {
            Icon(Icons.Outlined.Fullscreen, "Enter immersive mode")
        }
        FilledTonalButton(onClick = { mode.value = StudioMode.Embedded }) { Text("Done") }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            tools()
        }
        TextButton(onClick = toggleInspector) {
            Text(if (inspectorVisible) "Hide inspector" else "Show inspector")
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun FullscreenStudio(
    session: StudioSession,
    heading: @Composable () -> Unit,
    canvas: @Composable (Modifier) -> Unit,
    tools: @Composable () -> Unit,
    inspect: @Composable () -> Unit,
) {
    val mode = session.mode
    var inspectorVisible by rememberSaveable { mutableStateOf(true) }
    Dialog(onDismissRequest = { mode.value = mode.value.back() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            if (mode.value.immersive) {
                ImmersiveStudio(mode, canvas, tools, inspect, session.connection.port?.second)
            } else {
                Column {
                    StudioHeader(heading, tools, inspectorVisible, { inspectorVisible = !inspectorVisible }, mode)
                    StudioPanel(inspectorVisible, canvas, inspect)
                }
            }
        }
    }
}

@Composable
private fun StudioPanel(
    inspectorVisible: Boolean,
    canvas: @Composable (Modifier) -> Unit,
    inspect: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (!inspectorVisible) {
            canvas(Modifier.fillMaxSize())
        } else if (maxWidth >= 660.dp) {
            Row(Modifier.fillMaxSize()) {
                canvas(Modifier.weight(1f).fillMaxHeight())
                Column(
                    Modifier
                        .widthIn(max = 340.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                ) { inspect() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                canvas(Modifier.weight(1.3f).fillMaxWidth())
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                ) { inspect() }
            }
        }
    }
}

@Composable
private fun StudioInspector(
    selection: StudioSelection,
    model: WorkflowsViewModel,
    editable: Boolean,
    capabilities: com.gaiaframework.gaia.core.model.WorkflowCapabilities?,
) {
    val diagram = selection.diagram
    val selected = selection.selected
    val select = selection.select
    if (selected != null) {
        SelectedStepHeading(diagram, selected)
        SelectedStepControls(selection, model, editable)
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
    }
    if (diagram.nodes.size <= 12) {
        Text("Step outline", style = MaterialTheme.typography.titleMedium)
        val choices = remember(diagram) { diagram.inRouteOrder().map { it.id to it.label } }
        Choices(choices, selected, select)
    } else if (selected == null) {
        InspectorHint(editable)
    }
    if (editable) CanvasInsert(selection, capabilities, model)
}

@Composable
private fun InspectorHint(editable: Boolean) {
    Text("Step inspector", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    Text(
        if (editable) {
            "Tap a step to see its connections. Touch and hold a step, then drag to move it."
        } else {
            "Tap a step to see its connections. Drag the canvas to pan and pinch to zoom."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
    )
}

@Composable
private fun SelectedStepControls(
    selection: StudioSelection,
    model: WorkflowsViewModel,
    editable: Boolean,
) {
    val graph = selection.graph
    val diagram = selection.diagram
    val draft = selection.draft ?: return
    val node = draft.node
    val id = node.getValue("id").jsonPrimitive.content
    val edges = diagram.links.filter { it.from == id }
    Text("Step ID · " + id, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    edges.forEach { edge ->
        val destination = diagram.nodes.firstOrNull { it.id == edge.to }?.label ?: edge.to
        Text(edge.outcome.replaceFirstChar(Char::uppercase) + " → " + destination, style = MaterialTheme.typography.bodyMedium)
    }
    if (!editable) return
    NodeInspector(
        draft,
        diagram.nodes.map { it.id }.filter { it != id },
        model,
    ) { replacement -> model.editGraph(WorkflowGraphEditor.show(WorkflowGraphLayout.replaceNode(graph, id, replacement))) }
    NodeLinks(
        node,
        diagram,
        edges,
    ) { outcome, target -> model.editGraph(WorkflowGraphEditor.show(WorkflowGraphLayout.link(graph, id, outcome, target))) }
    var remove by remember(id) { mutableStateOf(false) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (diagram.entry != id) {
            TextButton(onClick = {
                model.editGraph(WorkflowGraphEditor.show(JsonObject(graph + ("entry" to JsonPrimitive(id)))))
            }) { Text("Set as entry") }
        }
        TextButton(onClick = { remove = true }) { Text("Remove step") }
    }
    if (remove) {
        AlertDialog(
            onDismissRequest = { remove = false },
            title = { Text("Remove " + (diagram.nodes.find { it.id == id }?.label ?: id) + "?") },
            text = { Text("This also removes the connections to this step.") },
            confirmButton = {
                TextButton(onClick = {
                    remove = false
                    model.editGraph(WorkflowGraphEditor.show(WorkflowGraphLayout.removeNode(graph, id)))
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { remove = false }) { Text("Keep step") } },
        )
    }
}

@Composable
private fun NodeLinks(
    node: JsonObject,
    diagram: WorkflowDiagram,
    edges: List<GraphLink>,
    link: (String, String) -> Unit,
) {
    val id = node.getValue("id").jsonPrimitive.content
    if (node["kind"] == JsonPrimitive("output")) return
    val outcomes = (WorkflowGraphEditor.outcomes(node) + edges.map { it.outcome }).distinct()
    var outcome by remember(id, outcomes) { mutableStateOf(outcomes.first()) }
    Text("Connect outcome", style = MaterialTheme.typography.labelLarge)
    Choices(outcomes.map { it to it }, outcome) { outcome = it }
    if (diagram.nodes.size > 12) {
        WorkflowNavigator(diagram, emptyList(), { link(outcome, it) }, exclude = id)
    } else {
        val destinations = diagram.nodes.filter { it.id != id }.map { it.id to it.label }
        Choices(destinations, edges.find { it.outcome == outcome }?.to) { link(outcome, it) }
    }
}

@Composable
private fun NodeInspector(
    draft: StepDraft,
    stepIds: List<String>,
    model: WorkflowsViewModel,
    apply: (JsonObject) -> Unit,
) {
    TextButton(onClick = { draft.toggle() }) { Text(if (draft.open) "Close step inspector" else "Edit step") }
    if (!draft.open) return
    val editing = remember(draft.raw) { runCatching { WorkflowGraphEditor.parse(draft.raw) }.getOrNull() }
    if (editing != null) {
        WorkflowStepControls(editing, stepIds, model) { draft.raw = WorkflowGraphEditor.show(it) }
    }
    TextButton(onClick = { draft.advanced = !draft.advanced }) {
        Text(if (draft.advanced) "Hide step JSON" else "Advanced step JSON")
    }
    if (draft.advanced) Field("Step configuration JSON", draft.raw) { draft.raw = it }
    if (draft.error.isNotEmpty()) Text(draft.error, color = MaterialTheme.colorScheme.error)
    TextButton(onClick = { draft.applyChanges(apply) }) { Text("Apply step changes") }
}

private fun groupsForDisplay(
    graph: JsonObject,
    localGroups: Map<String, Boolean>,
) = readWorkflowGroups(graph).map { group ->
    group.copy(collapsed = localGroups[group.id] ?: group.collapsed)
}
