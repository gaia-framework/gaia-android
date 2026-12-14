package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.features.allowsProjectAlert
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings

@Composable
internal fun InboxGuide(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    if (state.offerSetup) {
        FirstVisit(!state.busy) { dispatch(InsightsAction.Settings) }
        return
    }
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
            Text("Updates here don’t start a chat.", style = MaterialTheme.typography.bodyMedium)
            Text(
                state.deliverySummary(),
                Modifier.padding(top = 4.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

internal val InsightsUiState.offerSetup get() = !enabled && settings?.status?.available == true

@Composable
private fun FirstVisit(
    enabled: Boolean,
    open: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.primary)
            Text("A private inbox for follow-ups", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text("GAIA can flag a deadline or a change to a project you follow. Open an update to see what changed and why.")
            Text(
                "Insights are off. Choose the sources GAIA can read and the topics to watch. " +
                    "Alerts are optional. Updates here don’t start a chat.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(open, enabled = enabled) { Text("Set up Insights") }
        }
    }
}

internal fun InsightsUiState.deliverySummary(): String {
    val settings = settings ?: return "Checking delivery…"
    val projectAlert = scope.projectId?.let { settings.preferences.allowsProjectAlert(it, settings.status) } == true
    return when {
        !collecting -> "Delivery is off"
        settings.preferences.needsSetup -> "Setup incomplete"
        scope.assistantId != null || !projectAlert && scope.projectId != null -> "This inbox only · No personal alerts"
        else -> settings.channelSummary(projectAlert)
    }
}

private fun InsightSettings.channelSummary(projectAlert: Boolean): String {
    val focus = activeFocus()
    val channels = selectedAlerts(projectAlert)
    return when {
        focus != null -> "Focus · Alerts paused until $focus"
        preferences.dailyLimit == 0 || status.notificationCeiling == 0 -> "Inbox only · Daily alert limit is zero"
        channels.isEmpty() -> "Inbox only · Alerts are off"
        projectAlert -> "Private project alerts · " + channels.joinToString(" · ")
        else -> "Selected alerts · " + channels.joinToString(" · ")
    }
}

private fun InsightSettings.selectedAlerts(projectAlert: Boolean) =
    buildList {
        if (preferences.toast && alertsAvailable) add("In-app")
        if (preferences.push && alertsAvailable) add("Push")
        if (!projectAlert && preferences.voice && voiceAvailable) add("Voice")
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
