package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun replaceBranch(
    branches: JsonArray,
    index: Int,
    branch: JsonObject,
): JsonArray = JsonArray(branches.mapIndexed { i, value -> if (i == index) branch else value })

@Composable
internal fun ParallelBranches(
    node: JsonObject,
    stepIds: List<String>,
    model: WorkflowsViewModel,
    change: (JsonObject) -> Unit,
) {
    val branches = node["branches"] as? JsonArray ?: return

    fun save(next: JsonArray) = change(JsonObject(node + ("branches" to next)))
    branches.forEachIndexed { index, element ->
        val branch = element as? JsonObject ?: return@forEachIndexed
        val name = (branch["id"] as? JsonPrimitive)?.content.orEmpty()
        key(name, index) {
            var editing by remember { mutableStateOf(false) }
            TextButton(onClick = { editing = !editing }) { Text("Branch " + name.ifEmpty { (index + 1).toString() }) }
            if (editing) {
                ChildWorkflowPicker(branch, model) { save(replaceBranch(branches, index, it)) }
                ValueMapping("Branch input", branch["input"], stepIds) { input ->
                    save(replaceBranch(branches, index, JsonObject(branch + ("input" to input))))
                }
                var newName by remember(name) { mutableStateOf(name) }
                Field("Branch name", newName) { newName = it }
                val used = branches.any { (it as? JsonObject)?.get("id") == JsonPrimitive(newName.trim()) }
                TextButton(
                    onClick = { save(replaceBranch(branches, index, JsonObject(branch + ("id" to JsonPrimitive(newName.trim()))))) },
                    enabled = newName.isNotBlank() && !used,
                ) { Text("Rename branch") }
                TextButton(onClick = { save(JsonArray(branches.filterIndexed { i, _ -> i != index })) }) { Text("Remove branch") }
            }
        }
    }
    TextButton(onClick = {
        val existing = branches.map { (it as? JsonObject)?.get("id") }.toSet()
        val id = generateSequence(1) { it + 1 }.map { JsonPrimitive("branch-" + it) }.first { it !in existing }
        val next = JsonObject(mapOf("id" to id, "input" to JsonObject(mapOf("from" to JsonPrimitive("input")))))
        save(JsonArray(branches + next))
    }, enabled = branches.size < 32) { Text("Add branch") }
}
