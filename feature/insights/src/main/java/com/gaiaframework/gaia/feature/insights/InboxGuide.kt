package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings

@Composable
internal fun InboxGuide(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 12.dp, bottom = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.primary)
                Text("Private inbox", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton({ dispatch(InsightsAction.Settings) }, enabled = !state.busy) { Text("Controls") }
            }
            Text("Updates appear here without starting a new chat.", style = MaterialTheme.typography.bodyMedium)
            Text(
                state.deliverySummary(),
                Modifier.padding(top = 4.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

internal fun InsightsUiState.deliverySummary(): String {
    val settings = settings ?: return "Checking delivery…"
    if (!collecting) return "Delivery is off"
    if (scope != InsightScope()) return "This inbox only · No personal alerts"
    val focus = settings.activeFocus()
    val channels = settings.selectedAlerts()
    return when {
        focus != null -> "Focus · Alerts paused until $focus"
        settings.preferences.dailyLimit == 0 || settings.status.notificationCeiling == 0 -> "Inbox only · Daily alert limit is zero"
        channels.isEmpty() -> "Inbox only · Alerts are off"
        else -> "Selected alerts · " + channels.joinToString(" · ")
    }
}

private fun InsightSettings.selectedAlerts() =
    buildList {
        if (preferences.toast && alertsAvailable) add("In-app")
        if (preferences.push && alertsAvailable) add("Push")
        if (preferences.voice && voiceAvailable) add("Voice")
    }

internal fun InsightsUiState.inboxNotice(): String? {
    val settings = settings ?: return null
    val prefs = settings.preferences
    return when {
        !settings.status.available -> "This server has disabled Insights. You can still remove permissions in Controls."
        settings.previewOnly -> settings.previewMessage()
        !prefs.enabled -> "Insights are off. Open Controls to enable checks and choose sources."
        prefs.paused -> "Checks are paused. Open Controls to resume with the same permissions."
        !settings.status.running -> "Background checks are unavailable. Recent changes may be missing."
        else -> prefs.setupNotice(scope)
    }
}

private fun InsightPreferences.setupNotice(scope: InsightScope): String? {
    val project = scope.projectId
    val assistant = scope.assistantId
    return when {
        project != null && "project:$project" !in sources -> "This project is off. Review Sources and access in Controls."
        assistant != null && "assistant:$assistant" !in sources -> "This assistant is off. Review Sources and access in Controls."
        sources.isEmpty() -> "Choose a source in Controls before GAIA can check for updates."
        categories.isEmpty() -> "Choose what to watch for in Controls."
        else -> null
    }
}
