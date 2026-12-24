package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.model.AgentTeamRole

private const val MAX_FALLBACKS = 3

private fun AgentTeamRole.primaryModel(options: TeamOptions) = options.assistants.firstOrNull { it.id == assistantId }?.model

internal fun AgentTeamRole.validFallbacks(options: TeamOptions): Boolean {
    val primary = primaryModel(options)
    return fallbackModels.size <= MAX_FALLBACKS &&
        fallbackModels.distinct().size == fallbackModels.size &&
        fallbackModels.all { it != primary && it.length in 1..255 && it.none(Char::isWhitespace) }
}

@Composable
internal fun TeamFallbacks(
    role: AgentTeamRole,
    options: TeamOptions,
    update: (List<String>) -> Unit,
) {
    val models = role.fallbackModels
    var open by remember { mutableStateOf(models.isNotEmpty()) }
    TextButton(enabled = options.canChange, onClick = { open = !open }) {
        Text(if (open) "Hide fallback models" else "Fallback models (${models.size})")
    }
    if (!role.validFallbacks(options)) PresetError("Choose up to three different models other than the assistant’s model.")
    if (!open) return
    LaunchedEffect(Unit) {
        if (options.models.isEmpty()) options.requestModels?.invoke()
    }
    Text(
        "Choose up to three models. In Hybrid or Automatic mode, GAIA tries them in order after a temporary error, before any action. " +
            "Other providers may receive the task.",
        style = MaterialTheme.typography.bodySmall,
    )
    models.forEachIndexed { index, id -> FallbackRow(index, id, models, options.canChange, update) }
    if (models.size < MAX_FALLBACKS) {
        val available = options.models.filter { it.supportsTools == true && it.id != role.primaryModel(options) && it.id !in models }
        GaiaChoicePicker(
            "Add fallback model",
            "",
            available.distinctBy { it.id }.map { GaiaChoice(it.id, it.name, it.id) },
            options.canChange,
        ) { update(models + it) }
        if (available.isEmpty()) EmptyModelList(options)
    }
}

@Composable
private fun EmptyModelList(options: TeamOptions) {
    val request = options.requestModels
    if (options.models.isEmpty() && request != null) {
        TextButton(onClick = request, enabled = options.canChange) { Text("Refresh models") }
    } else {
        Text("No other tool-capable models available.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun FallbackRow(
    index: Int,
    id: String,
    models: List<String>,
    enabled: Boolean,
    update: (List<String>) -> Unit,
) {
    Text("${index + 1}. $id", style = MaterialTheme.typography.bodyMedium)
    FlowRow {
        if (index > 0) {
            TextButton(enabled = enabled, onClick = {
                update(models.toMutableList().apply { add(index - 1, removeAt(index)) })
            }) { Text("Move up") }
        }
        TextButton(enabled = enabled, onClick = { update(models - id) }) { Text("Remove fallback ${index + 1}") }
    }
}
