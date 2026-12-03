package com.gaiaframework.gaia.feature.integrations

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.IntegrationCapability

@Composable
internal fun IntegrationCapabilityChoices(
    groups: List<IntegrationCapabilityGroup>,
    selected: Set<String>,
    enabled: Boolean,
    status: (String) -> String? = { null },
    onChange: (String, Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        groups.forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(group.label, style = MaterialTheme.typography.titleSmall)
                group.capabilities.forEach { capability ->
                    CapabilityChoice(capability, capability.id in selected, enabled, status(capability.id)) {
                        onChange(capability.id, it)
                    }
                }
            }
        }
    }
}

@Composable
private fun CapabilityChoice(
    capability: IntegrationCapability,
    selected: Boolean,
    enabled: Boolean,
    status: String?,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
                .heightIn(min = 64.dp)
                .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(capability.name, style = MaterialTheme.typography.titleSmall)
            if (capability.description.isNotBlank()) {
                Text(capability.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            status?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
