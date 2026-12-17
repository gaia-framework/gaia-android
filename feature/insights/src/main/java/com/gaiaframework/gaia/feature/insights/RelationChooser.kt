package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.GoalRelation
import com.gaiaframework.gaia.core.model.insights.SituationLink

@Composable
internal fun RelationChooser(
    link: SituationLink,
    enabled: Boolean,
    save: (GoalRelation) -> Unit,
) {
    var open by remember(link) { mutableStateOf(false) }
    val label =
        when {
            link.needsReview -> "Review changed link"
            link.relation != null -> "Edit relationship"
            else -> "Link to goal"
        }
    TextButton(
        { open = true },
        Modifier.semantics { contentDescription = "$label for ${link.title}" },
        enabled = enabled,
    ) { Text(label) }
    if (!open) return
    var selected by remember(link) { mutableStateOf(link.relation ?: GoalRelation.RelatesTo) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Relationship to goal") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(link.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("Choose how this update relates to the goal. A link never completes a goal.")
                }
                GoalRelation.entries.forEach { relation ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected == relation, role = Role.RadioButton) {
                                selected = relation
                            }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RadioButton(selected == relation, onClick = null)
                        Text(relation.description())
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                open = false
                save(selected)
            }, enabled = enabled) {
                Text(if (link.needsReview) "Confirm again" else "Save relationship")
            }
        },
        dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
    )
}

internal fun GoalRelation.description() =
    when (this) {
        GoalRelation.RelatesTo -> "Related to goal"
        GoalRelation.DependsOn -> "Goal depends on this"
        GoalRelation.Blocks -> "Blocks goal"
        GoalRelation.Supports -> "Supports goal"
        GoalRelation.Verifies -> "Verifies a result"
        GoalRelation.Supersedes -> "Replaces a result"
        GoalRelation.Fulfills -> "Fulfills a commitment"
    }
