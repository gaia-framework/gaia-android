package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.AgentTeamResultProperty
import com.gaiaframework.gaia.core.model.AgentTeamResultSchema

private val types =
    listOf(
        GaiaChoice("string", "Text"),
        GaiaChoice("integer", "Whole number"),
        GaiaChoice("number", "Number"),
        GaiaChoice("boolean", "True or false"),
    )

data class TeamResultField(
    val key: String = "",
    val type: String = "string",
    val required: Boolean = true,
) {
    fun validKey(fields: List<TeamResultField>) =
        key.isTaskKey() && key != "constructor" && key != "prototype" && fields.count { it.key == key } == 1
}

fun AgentTeamResultSchema?.toResultFields(): List<TeamResultField> =
    this?.properties?.map { (key, property) -> TeamResultField(key, property.type, key in required) }.orEmpty()

internal fun List<TeamResultField>.validSchema() = size <= 12 && all { field -> field.validKey(this) && types.any { it.id == field.type } }

internal fun List<TeamResultField>.toResultSchema(): AgentTeamResultSchema? =
    if (isEmpty()) {
        null
    } else {
        AgentTeamResultSchema(
            type = "object",
            properties = associate { it.key to AgentTeamResultProperty(it.type) },
            required = filter { it.required }.map { it.key },
        )
    }

@Composable
internal fun TeamResultEditor(
    draft: TeamRequirements,
    enabled: Boolean,
    change: (TeamRequirements) -> Unit,
) {
    val fields = draft.fields
    val structured = fields.isNotEmpty()
    TeamToggle("Require a structured result", structured, enabled) {
        change(draft.copy(fields = if (it) listOf(TeamResultField()) else emptyList()))
    }
    if (!structured) {
        OutlinedTextField(
            draft.expectedResult,
            { change(draft.copy(expectedResult = it.take(2_000))) },
            Modifier.fillMaxWidth(),
            enabled = enabled,
            label = { Text("Expected result") },
        )
        return
    }
    Text("Define up to 12 fields instead of a free-text expectation.", style = MaterialTheme.typography.bodySmall)
    fields.forEachIndexed { i, _ ->
        ResultField(fields, i, enabled) { updated ->
            val edited = fields.toMutableList()
            if (updated == null) edited.removeAt(i) else edited[i] = updated
            change(draft.copy(fields = edited))
        }
    }
    TextButton(onClick = { change(draft.copy(fields = fields + TeamResultField())) }, enabled = enabled && fields.size < 12) {
        Text("Add result field")
    }
}

@Composable
private fun ResultField(
    fields: List<TeamResultField>,
    index: Int,
    enabled: Boolean,
    change: (TeamResultField?) -> Unit,
) {
    val field = fields[index]
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                field.key,
                { change(field.copy(key = it.take(48))) },
                Modifier.fillMaxWidth(),
                label = { Text("Field ${index + 1} name") },
                enabled = enabled,
                singleLine = true,
                isError = field.key.isNotEmpty() && !field.validKey(fields),
                supportingText = { Text("Use a unique name such as total_count.") },
            )
            GaiaChoicePicker("Field type", field.type, types, enabled) { change(field.copy(type = it)) }
            TeamToggle("Required", field.required, enabled) { change(field.copy(required = it)) }
            if (fields.size > 1) {
                TextButton(onClick = { change(null) }, enabled = enabled) { Text("Remove field ${index + 1}") }
            }
        }
    }
}
