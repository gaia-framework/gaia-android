package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.model.WorkflowFunction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Composable
internal fun WorkflowStepControls(
    node: JsonObject,
    stepIds: List<String>,
    model: WorkflowsViewModel,
    change: (JsonObject) -> Unit,
) {
    val kind = (node["kind"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return
    val source =
        when (kind) {
            "tool" -> toolFunctionField(node, model, change)
            "agent" -> {
                TeamWorkflowField(node, model, change)
                AgentToolsField(node, model, change)
                null
            }
            else -> null
        }
    WorkflowNodeResources(node, model.resourceDirectory, source, change)
    StepFields(node, stepIds, model, change)
}

@Composable
private fun toolFunctionField(
    node: JsonObject,
    model: WorkflowsViewModel,
    change: (JsonObject) -> Unit,
): String? {
    val name = ((node["function"] as? JsonObject)?.get("name") as? JsonPrimitive)?.content
    val projectId = model.current.selected?.projectId
    val details =
        workflowLookup(model, name, projectId) {
            if (name.isNullOrBlank()) {
                null
            } else {
                model.current.capabilities
                    ?.functions
                    ?.find { it.name == name }
                    ?: model.repository
                        .capabilities(projectId, name)
                        .functions
                        .find { it.name == name }
            }
        }.value
    if (!name.isNullOrBlank()) Text("Function · " + name)
    FunctionSearch(model, "Choose function", listOfNotNull(name)) { chosen ->
        val ref = JsonObject(mapOf("kind" to JsonPrimitive("registered"), "name" to JsonPrimitive(chosen.name)))
        change(JsonObject(node + ("function" to ref)))
    }
    FunctionDetails(details)
    return details?.accountSource
}

@Composable
private fun AgentToolsField(
    node: JsonObject,
    model: WorkflowsViewModel,
    change: (JsonObject) -> Unit,
) {
    val allowed = (node["tools"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
    FunctionSearch(model, "Choose allowed tools", allowed) { selected ->
        val names = if (selected.name in allowed) allowed - selected.name else allowed + selected.name
        change(JsonObject(node + ("tools" to JsonArray(names.map(::JsonPrimitive)))))
    }
}

@Composable
private fun FunctionSearch(
    model: WorkflowsViewModel,
    label: String,
    selected: List<String>,
    choose: (WorkflowFunction) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) { Text(if (open) "Close function picker" else label) }
    if (!open) return
    var query by remember { mutableStateOf("") }
    val projectId = model.current.selected?.projectId
    Field("Find a function", query) { query = it }
    PagedWorkflowOptions(query, projectId, "functions", { search, cursor ->
        val page = model.repository.capabilities(projectId, search, cursor)
        OptionPage(page.functions, page.nextCursor) { it.name }
    }) { items ->
        items.forEach { option ->
            androidx.compose.material3.FilterChip(
                selected = option.name in selected,
                onClick = { choose(option) },
                label = { Text(option.name) },
            )
        }
    }
}

@Composable
private fun FunctionDetails(function: WorkflowFunction?) {
    if (function == null) return
    Text(function.description)
    function.parameters?.let { Text(WorkflowGraphEditor.show(it)) }
    function.outputSchema?.let {
        Text("Function output")
        Text(WorkflowGraphEditor.show(it))
    }
    function.approvalMode?.let { Text("Approval · " + it) }
}
