package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.gaiaframework.gaia.core.model.WorkflowCapabilities
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

@Composable
internal fun CanvasInsert(
    selection: StudioSelection,
    capabilities: WorkflowCapabilities?,
    model: WorkflowsViewModel,
) {
    val graph = selection.graph
    val diagram = selection.diagram
    val selected = selection.selected
    val select = selection.select
    val target = selected?.takeIf { id -> diagram.nodes.any { it.id == id } } ?: diagram.entry
    var choosing by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf<String?>(null) }
    TextButton(onClick = { choosing = !choosing }) { Text("Add a step") }
    if (!choosing) return
    Choices(
        capabilities
            ?.nodeKinds
            .orEmpty()
            .filter { it in WorkflowGraphEditor.supportedKinds }
            .map { it to it },
        null,
    ) { kind = it }
    val selectedKind = kind ?: return
    ConfigureStep(StepInsertion(selectedKind, target.ifBlank { "entry" }, diagram.nodes.map { it.id }), model, { kind = null }) { raw ->
        val step = WorkflowGraphEditor.parse(raw)
        val id = step.getValue("id").jsonPrimitive.content
        val changed =
            if (diagram.nodes.isEmpty()) {
                JsonObject(graph + mapOf("nodes" to JsonArray(listOf(step)), "entry" to JsonPrimitive(id)))
            } else {
                WorkflowGraphEditor.insert(graph, step, target)
            }
        model.editGraph(WorkflowGraphEditor.show(changed))
        select(id)
        kind = null
        choosing = false
    }
}

internal data class StepInsertion(
    val kind: String,
    val target: String,
    val stepIds: List<String>,
)

@Composable
internal fun ConfigureStep(
    insertion: StepInsertion,
    model: WorkflowsViewModel,
    close: () -> Unit,
    insert: (String) -> Unit,
) {
    val (kind, target, stepIds) = insertion
    val seed = remember(kind) { WorkflowGraphEditor.node(kind) }
    var node by remember(seed) { mutableStateOf(seed) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Add $kind before $target") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Field(
                    "Step ID",
                    node["id"]?.jsonPrimitive?.content.orEmpty(),
                ) { id -> node = JsonObject(node + ("id" to JsonPrimitive(id))) }
                WorkflowStepControls(node, stepIds, model) { node = it }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { insert(node.toString()) },
                enabled =
                    node["id"]?.jsonPrimitive?.content?.isNotBlank() == true && node["id"]?.jsonPrimitive?.content !in stepIds,
            ) { Text("Insert step") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Close") } },
    )
}
