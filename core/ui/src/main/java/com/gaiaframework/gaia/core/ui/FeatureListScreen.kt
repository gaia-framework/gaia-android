@file:Suppress("FunctionNaming")

package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard

@Composable
fun FeatureListScreen(
    title: String,
    actions: List<FeatureAction>,
    onAction: (FeatureAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(360.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                Text(title, style = MaterialTheme.typography.headlineMedium)
                Text(
                    if (title == "Create") "Make something with GAIA." else "Your tools, connections and preferences.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(actions, key = FeatureAction::route) { action ->
            GaiaCard(onClick = { onAction(action) }) {
                ListItem(
                    headlineContent = { Text(action.title, style = MaterialTheme.typography.titleMedium) },
                    supportingContent = { Text(action.supporting, style = MaterialTheme.typography.bodyMedium) },
                    leadingContent = {
                        Icon(featureIcon(action.route), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = { Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
    }
}

private val featureIcons =
    mapOf(
        "assistants" to Icons.Outlined.AutoAwesome,
        "prompts" to Icons.Outlined.Description,
        "speech" to Icons.Outlined.RecordVoiceOver,
        "media" to Icons.Outlined.PermMedia,
        "notifications" to Icons.Outlined.Notifications,
        "integrations" to Icons.Outlined.Link,
        "devices" to Icons.Outlined.Devices,
        "memory" to Icons.Outlined.Psychology,
        "account" to Icons.Outlined.Security,
    )

private fun featureIcon(route: String): ImageVector = featureIcons[route] ?: Icons.Outlined.Settings
