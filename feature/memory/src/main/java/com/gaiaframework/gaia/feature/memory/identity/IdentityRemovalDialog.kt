package com.gaiaframework.gaia.feature.memory.identity

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.gaiaframework.gaia.core.model.IdentityEntry
import com.gaiaframework.gaia.core.model.IdentityRemovalImpact
import kotlinx.coroutines.CancellationException

@Composable
internal fun IdentityRemovalDialog(
    entry: IdentityEntry?,
    state: IdentityUiState,
    model: IdentityViewModel,
    dismiss: () -> Unit,
    confirm: () -> Unit,
) {
    var preview by remember(entry, state.assistantId) { mutableStateOf<IdentityRemovalImpact?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(model, entry, state.assistantId, attempt) {
        failed = false
        preview =
            try {
                model.impact(entry?.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
                null
            }
    }
    val name = state.displayName()
    val destination = if (entry == null) "All destinations" else state.destinationName(entry.projectId)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (entry == null) "Reset $name’s entire journal?" else "Forget this entry?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("$name · $destination")
                entry?.let { Text(it.content) }
                Text("Removed entries and their revisions cannot be restored.")
                RemovalImpactStatus(preview, failed) { attempt++ }
            }
        },
        confirmButton = {
            TextButton(onClick = confirm, enabled = preview != null && !state.busy) {
                Text(if (entry == null) "Reset journal" else "Forget entry")
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}

@Composable
private fun RemovalImpactStatus(
    impact: IdentityRemovalImpact?,
    failed: Boolean,
    retry: () -> Unit,
) {
    when {
        failed -> {
            Text("Could not load the removal preview.")
            TextButton(onClick = retry) { Text("Retry") }
        }
        impact == null -> Text("Checking affected entries…")
        else -> {
            Text("Journal entries to remove · ${impact.entries}")
            Text("Dependent entries affected · ${impact.derivedEntries}")
            Text("Shared lessons affected · ${impact.sharedLessons}")
            if (impact.affectedTendencies.isNotEmpty()) {
                Text("Affected tendencies")
                impact.affectedTendencies.forEach { Text("• " + it.content) }
                if (impact.affectedTendenciesTruncated) Text("Additional tendencies are affected.")
            }
        }
    }
}

private fun IdentityUiState.displayName() = assistantName ?: if (assistantId == null) "GAIA" else "Assistant"

internal fun IdentityUiState.destinationName(projectId: String?) =
    projectId?.let { id -> projects.firstOrNull { it.id == id }?.name ?: "Project" } ?: "Personal"
