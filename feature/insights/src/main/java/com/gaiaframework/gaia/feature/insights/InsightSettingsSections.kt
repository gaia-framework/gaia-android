package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import kotlinx.coroutines.launch

@Composable
internal fun SettingsGroup(content: @Composable () -> Unit) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

@Composable
internal fun SettingsLinks(
    list: LazyListState,
    available: Boolean,
    priorities: Boolean,
) {
    val coroutine = rememberCoroutineScope()
    val links = settingsLinks(priorities)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle("Jump to")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val textWidth = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
            val columns =
                when {
                    textWidth >= 660.dp -> links.size
                    textWidth >= 360.dp -> 3
                    textWidth >= 220.dp -> 2
                    else -> 1
                }
            FlowRow(maxItemsInEachRow = columns, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                links.forEachIndexed { index, name ->
                    OutlinedButton(
                        onClick = { coroutine.launch { list.scrollToItem(index + 2) } },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) { Text(name) }
                }
            }
        }
        Text(
            if (available) "Switches on this page save automatically." else "You can still remove permissions.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun settingsLinks(priorities: Boolean) =
    listOfNotNull("Priorities".takeIf { priorities }, "Delivery", "Sources", "Schedule", "Topics", "Permissions")

internal val InsightPreferences.needsSetup get() = sources.isEmpty() || categories.isEmpty()

@Composable
internal fun SetupGuide() {
    SettingsGroup {
        SectionTitle("How to get started")
        Text("After enabling Insights, choose sources and topics. You can withdraw access here at any time.")
        Text("Updates stay in your private inbox. In-app alerts, push and voice offers are separate choices.")
    }
}

@Composable
internal fun NextSetupStep(
    settings: InsightSettings,
    list: LazyListState,
    priorities: Boolean,
) {
    val prefs = settings.preferences
    if (!prefs.enabled || !prefs.needsSetup || !settings.status.available) return
    val section = if (prefs.sources.isEmpty()) "Sources" else "Topics"
    Text(
        "Choose at least one source and one topic. You can keep updates in your inbox without turning on alerts.",
        style = MaterialTheme.typography.bodyMedium,
    )
    SetupLink(list, priorities, section, "Choose ${section.lowercase()}")
}

@Composable
internal fun ContinueSetup(
    settings: InsightSettings,
    list: LazyListState,
    priorities: Boolean,
) {
    val prefs = settings.preferences
    if (!settings.status.available || prefs.sources.isEmpty() || prefs.categories.isNotEmpty()) return
    Text("Source selected. Choose what to watch for next.", style = MaterialTheme.typography.bodyMedium)
    SetupLink(list, priorities, "Topics", "Continue to topics")
}

@Composable
private fun SetupLink(
    list: LazyListState,
    priorities: Boolean,
    section: String,
    label: String,
) {
    val coroutine = rememberCoroutineScope()
    val offset = settingsLinks(priorities).indexOf(section) + 2
    OutlinedButton({ coroutine.launch { list.scrollToItem(offset) } }) { Text(label) }
}

private fun InsightSettings.workerLabel() =
    when {
        !status.available -> "This server has disabled Insights. You can still turn off Insights or clear history."
        !preferences.enabled -> "Checks are off"
        preferences.paused -> "Checks paused"
        preferences.needsSetup -> "Setup incomplete"
        previewOnly -> previewMessage()
        status.running -> "Background checks active"
        else -> "Background checks unavailable"
    }

@Composable
internal fun WorkerStatus(
    settings: InsightSettings,
    active: Boolean,
) {
    val status = settings.status
    val queue =
        status.oldestDueSeconds
            ?.takeIf { active && !settings.preferences.needsSetup }
            ?.let { " · Oldest pending check $it s" }
            .orEmpty()
    val (icon, color) =
        when {
            !active || settings.preferences.needsSetup -> Icons.Outlined.Info to MaterialTheme.colorScheme.onSurfaceVariant
            status.running -> Icons.Outlined.CheckCircle to MaterialTheme.colorScheme.primary
            else -> Icons.Outlined.WarningAmber to MaterialTheme.colorScheme.error
        }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = color)
        Text(settings.workerLabel() + queue, style = MaterialTheme.typography.labelLarge, color = color)
    }
}
