package com.gaiaframework.gaia.feature.tasks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

// The dialog and sheet can come and go. Keep edits in memory with the selected
// step, and drop stale edits if that step is replaced or the selection changes.
@Composable
internal fun rememberStepDraft(
    graph: JsonObject,
    selected: String?,
): StepDraft? {
    val node =
        remember(graph, selected) {
            val id = selected?.let(::JsonPrimitive) ?: return@remember null
            graph
                .getValue("nodes")
                .jsonArray
                .firstOrNull { it.jsonObject["id"] == id }
                ?.jsonObject
        }
    return remember(node) { node?.let(::StepDraft) }
}

internal class StepDraft(
    val node: JsonObject,
) {
    var open by mutableStateOf(false)
        private set
    var raw by mutableStateOf("")
    var advanced by mutableStateOf(false)
    var error by mutableStateOf("")
        private set

    fun toggle() {
        open = !open
        raw = if (open) WorkflowGraphEditor.show(node) else ""
        advanced = false
        error = ""
    }

    fun applyChanges(apply: (JsonObject) -> Unit) {
        runCatching { apply(WorkflowGraphEditor.parse(raw)) }
            .onSuccess { toggle() }
            .onFailure { error = it.message ?: "Invalid step" }
    }
}
