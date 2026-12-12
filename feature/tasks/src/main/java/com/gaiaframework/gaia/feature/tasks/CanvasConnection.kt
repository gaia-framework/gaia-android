package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

internal class CanvasConnection(
    private val documentId: String?,
) {
    var port by mutableStateOf<Pair<String, String>?>(null)
        private set

    fun begin(
        id: String,
        outcome: String,
    ) {
        port = id to outcome
    }

    fun cancel() {
        port = null
    }

    fun reconcile(
        currentDocumentId: String?,
        graph: JsonObject,
        editable: Boolean,
    ) {
        val (source, outcome) = port ?: return
        if (!editable || currentDocumentId != documentId) {
            cancel()
            return
        }
        val node =
            graph
                .getValue("nodes")
                .jsonArray
                .firstOrNull { it.jsonObject["id"] == JsonPrimitive(source) }
                ?.jsonObject
        if (node == null || outcome !in WorkflowGraphEditor.outcomes(node)) {
            cancel()
        }
    }

    fun complete(
        currentDocumentId: String?,
        graph: JsonObject,
        target: String,
        editable: Boolean,
    ): JsonObject? {
        reconcile(currentDocumentId, graph, editable)
        val (source, outcome) = port ?: return null
        if (source == target || target !in WorkflowGraphEditor.targets(graph)) return null
        val changed = WorkflowGraphLayout.link(graph, source, outcome, target)
        cancel()
        return changed
    }
}

@Composable
internal fun WorkflowPortMenu(
    selection: StudioSelection,
    connection: CanvasConnection,
    compact: Boolean,
) {
    val pending = connection.port
    if (pending != null) {
        StudioAction("Cancel connection", Icons.Outlined.LinkOff, compact, connection::cancel)
        return
    }
    val id = selection.selected ?: return
    val node =
        selection.graph
            .getValue("nodes")
            .jsonArray
            .map { it.jsonObject }
            .firstOrNull { it["id"] == JsonPrimitive(id) } ?: return
    if (node["kind"] == JsonPrimitive("output")) return
    val outcomes = WorkflowGraphEditor.outcomes(node)
    var open by remember(id) { mutableStateOf(false) }
    Box {
        StudioAction("Connect", Icons.Outlined.Link, compact) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            outcomes.forEach { outcome ->
                DropdownMenuItem(text = { Text("Connect " + outcome) }, onClick = {
                    open = false
                    connection.begin(id, outcome)
                })
            }
        }
    }
}
