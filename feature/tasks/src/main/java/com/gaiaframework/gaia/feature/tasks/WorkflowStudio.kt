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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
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
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    val editable = state.canEdit && !state.busy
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
    val choose: (String) -> Unit = { nodeId ->
        val group = groups.firstOrNull { it.id == visual.groupByCard[nodeId] }
        if (group == null) pick(nodeId) else toggle(group)
    }
    val moveCard = editableMove(graph, diagram, model, editable, visual)
    val canvasSelection = CanvasSelection(selected, focus, camera) { selected = it }
    val findStep: (String) -> Unit = { id ->
        localGroups = localGroups + groups.filter { it.collapsed && id in it.nodeIds }.associate { it.id to false }
        pick(id)
        focus = WorkflowFocus(id, ++focusCounter)
    }
    val inspector = StudioSelection(graph, diagram, selected, findStep, editable)
    val tools: @Composable () -> Unit = {
        StudioTools(inspector, groups, visual, connection) { chosen ->
            model.editGraph(WorkflowGraphEditor.show(WorkflowGraphLayout.arrange(graph, chosen)))
            camera.requestFit()
        }
    }
    val inspect: @Composable () -> Unit = {
        WorkflowGroupControls(groups, toggle)
        GroupAuthoring(documentId, graph, diagram, editable) { model.editGraph(WorkflowGraphEditor.show(it)) }
        StudioInspector(inspector, model, editable, state.capabilities)
    }
    DiagramHeader { fullscreen = true }
    if (!fullscreen) {
        tools()
        WorkflowCanvas(visual.diagram, canvasSelection, choose, moveCard, Modifier.fillMaxWidth().height(248.dp))
        inspect()
    } else {
        FullscreenStudio(state.name, { fullscreen = false }, { modifier ->
            WorkflowCanvas(visual.diagram, canvasSelection, choose, moveCard, modifier)
        }, tools, inspect)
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
    Row {
        Text("Workflow diagram", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = { expand() }) { Text("Full screen") }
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
private fun FullscreenStudio(
    name: String,
    close: () -> Unit,
    canvas: @Composable (Modifier) -> Unit,
    tools: @Composable () -> Unit,
    inspect: @Composable () -> Unit,
) {
    var inspectorVisible by rememberSaveable { mutableStateOf(true) }
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Text(name.ifBlank { "Workflow designer" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(
                        onClick = { inspectorVisible = !inspectorVisible },
                    ) { Text(if (inspectorVisible) "Hide inspector" else "Show inspector") }
                    TextButton(onClick = { close() }) { Text("Done") }
                }
                androidx.compose.foundation.layout.FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    itemVerticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) { tools() }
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
    val graph = selection.graph
    val diagram = selection.diagram
    val selected = selection.selected
    val select = selection.select
    SelectedStepHeading(diagram, selected)
    if (diagram.nodes.size <= 12) {
        Text("Step outline", style = MaterialTheme.typography.titleMedium)
        Choices(diagram.nodes.map { it.id to it.label }, selected, select)
    }
    if (editable) CanvasInsert(selection, capabilities, model)
    val node =
        graph
            .getValue("nodes")
            .jsonArray
            .map { it.jsonObject }
            .firstOrNull { it["id"] == JsonPrimitive(selected) } ?: return
    val id = node.getValue("id").jsonPrimitive.content
    val edges = diagram.links.filter { it.from == id }
    Text(node.getValue("kind").jsonPrimitive.content + " · " + id)
    edges.forEach { Text(it.outcome + " → " + it.to) }
    if (!editable) return
    NodeInspector(
        node,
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
        if (diagram.entry !=
            id
        ) {
            TextButton(onClick = {
                model.editGraph(WorkflowGraphEditor.show(JsonObject(graph + ("entry" to JsonPrimitive(id)))))
            }) { Text("Set as entry") }
        }
        TextButton(onClick = { remove = true }) { Text("Remove step") }
    }
    if (remove) {
        AlertDialog(
            onDismissRequest = { remove = false },
            title = { Text("Remove " + id + "?") },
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
    Choices(diagram.nodes.filter { it.id != id }.map { it.id to it.label }, edges.find { it.outcome == outcome }?.to) { link(outcome, it) }
}

@Composable
private fun NodeInspector(
    node: JsonObject,
    stepIds: List<String>,
    model: WorkflowsViewModel,
    apply: (JsonObject) -> Unit,
) {
    var inspecting by remember(node["id"]) { mutableStateOf(false) }
    TextButton(onClick = { inspecting = !inspecting }) { Text(if (inspecting) "Close step inspector" else "Edit step") }
    if (!inspecting) return
    var raw by remember(node) { mutableStateOf(WorkflowGraphEditor.show(node)) }
    var error by remember(node) { mutableStateOf("") }
    val editing = remember(raw) { runCatching { WorkflowGraphEditor.parse(raw) }.getOrNull() }
    if (editing != null) {
        WorkflowStepControls(editing, stepIds, model) { raw = WorkflowGraphEditor.show(it) }
    }
    var advanced by remember(node["id"]) { mutableStateOf(false) }
    TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide step JSON" else "Advanced step JSON") }
    if (advanced) Field("Step configuration JSON", raw) { raw = it }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    TextButton(onClick = {
        runCatching { apply(WorkflowGraphEditor.parse(raw)) }.onSuccess { inspecting = false }.onFailure {
            error =
                it.message ?: "Invalid step"
        }
    }) { Text("Apply step changes") }
}

private fun groupsForDisplay(
    graph: JsonObject,
    localGroups: Map<String, Boolean>,
) = readWorkflowGroups(graph).map { group ->
    group.copy(collapsed = localGroups[group.id] ?: group.collapsed)
}
