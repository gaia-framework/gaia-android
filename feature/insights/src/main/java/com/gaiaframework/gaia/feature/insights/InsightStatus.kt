package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.Insight

@Composable
internal fun InsightStatus(
    entry: Insight,
    title: @Composable () -> Unit,
) {
    val priority = entry.priority ?: "urgent".takeIf { entry.urgent }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        title()
        if (priority != null) PriorityBadge(priority)
        if (entry.delivery?.protected == true) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.VerifiedUser, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Protected", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun PriorityBadge(priority: String) {
    val colors = MaterialTheme.colorScheme
    val (background, content) =
        when (priority) {
            "critical" -> colors.errorContainer to colors.onErrorContainer
            "urgent" -> colors.secondaryContainer to colors.onSecondaryContainer
            else -> colors.surfaceContainerHigh to colors.onSurfaceVariant
        }
    Surface(color = background, contentColor = content, shape = MaterialTheme.shapes.small) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (priority == "critical") Icon(Icons.Outlined.PriorityHigh, null, Modifier.size(16.dp))
            Text(priority.titleCase(), style = MaterialTheme.typography.labelMedium)
        }
    }
}
