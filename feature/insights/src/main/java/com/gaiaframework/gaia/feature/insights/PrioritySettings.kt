package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightReliability
import com.gaiaframework.gaia.core.model.insights.InsightSettings

private enum class PrioritySection(
    val title: String,
    val icon: ImageVector,
) {
    Priorities("Priorities and interests", Icons.Outlined.FormatListNumbered),
    Critical("Important alerts", Icons.Outlined.PriorityHigh),
    Delivery("Delivery and escalation", Icons.Outlined.NotificationsActive),
    Reminders("Automatic reminders", Icons.Outlined.Alarm),
    Planning("Planning and dependencies", Icons.Outlined.CalendarMonth),
    Learning("Feedback and learning", Icons.Outlined.Feedback),
}

@Composable
internal fun PrioritySettings(
    settings: InsightSettings,
    policy: InsightReliability,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    val prefs = settings.preferences
    var selected by remember(prefs.revision) { mutableStateOf<PrioritySection?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Priorities and protection")
        GaiaCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                PrioritySection.entries.forEachIndexed { index, section ->
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 52.dp))
                    PriorityRow(section, section.summary(policy), enabled) { selected = section }
                }
            }
        }
    }
    selected?.let { section ->
        PriorityDialog(section, settings, enabled, { selected = null }) {
            selected = null
            save(prefs.copy(reliability = it))
        }
    }
}

private fun PrioritySection.summary(policy: InsightReliability) =
    when (this) {
        PrioritySection.Priorities -> policy.describePriorities()
        PrioritySection.Critical -> policy.describeRules()
        PrioritySection.Delivery -> policy.describeDelivery()
        PrioritySection.Reminders -> policy.describeReminders()
        PrioritySection.Planning -> policy.describePlanning()
        PrioritySection.Learning -> policy.describeLearning()
    }

private fun InsightReliability.describeLearning() =
    when {
        learnOutcomes && learnBehavior == true -> "Learning from feedback and activity"
        learnBehavior == true -> "Learning from activity only"
        learnOutcomes -> "Learning from your feedback"
        else -> "Off · Review suggested changes"
    }

private fun InsightReliability.describeRules(): String {
    val rules = criticalCategories.size + criticalSources.size
    val projects = alertProjects.size
    val alerts = if (rules == 1) "1 critical rule" else "$rules critical rules"
    val scopes = if (projects == 1) "1 project" else "$projects projects"
    return if (rules + projects == 0) "Choose critical rules and project alerts" else "$alerts · $scopes"
}

private fun InsightReliability.describeReminders() =
    when {
        !autoReminders -> "Off · Personal commitments"
        leadMinutes == 0 -> "On · At the deadline"
        else -> "On · $leadMinutes min before"
    }

private fun InsightReliability.describePlanning() =
    when {
        predictiveAlerts == true && discoverDependencies -> "Conflicts, early alerts and repository links"
        predictiveAlerts == true -> "Schedule conflicts and early alerts"
        planning && discoverDependencies -> "Schedule conflicts and repository links"
        planning -> "Schedule conflicts only"
        discoverDependencies -> "Repository links only"
        else -> "Off · Check conflicts and repository links"
    }

private fun InsightReliability.describeDelivery(): String {
    val repeats =
        when (retryLimit) {
            0 -> "Follow-ups off"
            1 -> "1 follow-up"
            else -> "$retryLimit follow-ups"
        }
    val slots = if (reserve == 1) "1 reserved alert" else "$reserve reserved alerts"
    return "$slots · $repeats"
}

private fun InsightReliability.describePriorities() =
    when (priorities.size) {
        0 -> "Choose what comes first"
        1 -> "1 priority"
        else -> "${priorities.size} priorities"
    }

@Composable
private fun PriorityRow(
    section: PrioritySection,
    summary: String,
    enabled: Boolean,
    open: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = open).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(section.icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(section.title, style = MaterialTheme.typography.titleSmall)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}

@Composable
private fun PriorityFields(
    section: PrioritySection,
    settings: InsightSettings,
    draft: InsightReliability,
    edit: (InsightReliability) -> Unit,
) {
    when (section) {
        PrioritySection.Priorities -> PriorityList(draft, edit)
        PrioritySection.Critical -> CriticalAlerts(settings, draft, edit)
        PrioritySection.Delivery -> Escalation(settings, draft, edit)
        PrioritySection.Reminders -> AutomaticReminders(settings, draft, edit)
        PrioritySection.Planning -> PlanningControls(settings, draft, edit)
        PrioritySection.Learning -> FeedbackLearning(settings, draft, edit)
    }
}

@Composable
private fun PriorityDialog(
    section: PrioritySection,
    settings: InsightSettings,
    enabled: Boolean,
    close: () -> Unit,
    save: (InsightReliability) -> Unit,
) {
    val initial = settings.preferences.reliability ?: return
    var draft by remember(initial) { mutableStateOf(initial) }
    val edit: (InsightReliability) -> Unit = { draft = it }
    val ready = enabled && draft != initial && draft.validFor(settings.preferences)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(section.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PriorityFields(section, settings, draft, edit)
            }
        },
        confirmButton = { Button({ save(draft) }, enabled = ready) { Text("Save changes") } },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}
