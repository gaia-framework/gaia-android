package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.InsightReliability
import com.gaiaframework.gaia.core.model.insights.InsightSettings

@Composable
internal fun Escalation(
    settings: InsightSettings,
    draft: InsightReliability,
    edit: (InsightReliability) -> Unit,
) {
    val available = settings.status.available
    val cap = settings.preferences.dailyLimit
    Text("Reserve urgent alerts within your daily limit of $cap. Focus always applies.")
    NumericField("Reserved alerts", draft.reserve, 0..minOf(10, cap)) { edit(draft.copy(reserve = it)) }
    Toggle("Skip cooldown", draft.bypassCooldown, available || draft.bypassCooldown, "Urgent and critical alerts only.") {
        edit(draft.copy(bypassCooldown = it))
    }
    Toggle("Interrupt when busy", draft.allowBusy, available || draft.allowBusy, "Important or higher, when GAIA knows you’re busy.") {
        edit(draft.copy(allowBusy = it))
    }
    Toggle("Override quiet hours", draft.criticalQuiet, available || draft.criticalQuiet, "Critical alerts only.") {
        edit(draft.copy(criticalQuiet = it))
    }
    SectionTitle("Critical follow-ups")
    Text("Repeat until acknowledged, within your alert limits.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (count in 0..3) {
            FilterChip(
                selected = draft.retryLimit == count,
                onClick = { edit(draft.copy(retryLimit = count, retryMinutes = draft.retryDelay(count))) },
                label = { Text(if (count == 0) "Off" else count.toString()) },
                enabled = available || count == 0,
            )
        }
    }
    if (draft.retryLimit > 0) NumericField("Minutes between alerts", draft.retryMinutes, 5..120) { edit(draft.copy(retryMinutes = it)) }
}

private fun InsightReliability.retryDelay(count: Int) =
    when {
        count == 0 -> 0
        retryLimit == 0 -> 15
        else -> retryMinutes
    }

@Composable
internal fun AutomaticReminders(
    settings: InsightSettings,
    draft: InsightReliability,
    edit: (InsightReliability) -> Unit,
) {
    val server = settings.status
    val permitted = server.available && server.actionsEnabled && server.automaticRemindersEnabled != false
    val eligible = permitted && settings.preferences.canAutomateReminders
    Toggle(
        "Create scheduled reminders",
        draft.autoReminders,
        eligible || draft.autoReminders,
        "Let GAIA create tasks without asking for each new Personal commitment learned from a chat with a confirmed deadline.",
    ) { edit(draft.copy(autoReminders = it, leadMinutes = draft.leadMinutes.coerceIn(0, 1440))) }
    when {
        !permitted -> Text("Automatic reminders are unavailable on this server.")
        !eligible -> Text("Requires Commitments, learned memory and chat activity access.")
    }
    if (draft.autoReminders) {
        NumericField("Minutes before deadline", draft.leadMinutes, 0..1440) { edit(draft.copy(leadMinutes = it)) }
        Text("Use 0 for the deadline itself.")
    }
    Text("Turning this off leaves existing reminders in Scheduled tasks.")
}

@Composable
internal fun PlanningControls(
    settings: InsightSettings,
    draft: InsightReliability,
    edit: (InsightReliability) -> Unit,
) {
    val available = settings.status.available
    Toggle(
        "Flag schedule conflicts",
        draft.planning,
        available || draft.planning,
        "Check permitted sources for competing deadlines and gaps in your schedule.",
    ) {
        edit(
            draft.copy(
                planning = it,
                predictiveAlerts = draft.predictiveAlerts?.let { selected -> selected && it },
                effortMinutes = draft.effortMinutes.coerceIn(1, 480),
                travelMinutes = draft.travelMinutes.coerceIn(0, 240),
            ),
        )
    }
    if (draft.planning) {
        NumericField("Default effort in minutes", draft.effortMinutes, 1..480) { edit(draft.copy(effortMinutes = it)) }
        NumericField("Travel buffer in minutes", draft.travelMinutes, 0..240) { edit(draft.copy(travelMinutes = it)) }
    }
    EarlierAlerts(available, draft, edit)
    val eligible = available && settings.preferences.canDiscover
    Toggle(
        "Discover dependencies",
        draft.discoverDependencies,
        eligible || draft.discoverDependencies,
        "Allow GAIA to read your selected GitHub repositories to identify dependency links.",
    ) { edit(draft.copy(discoverDependencies = it)) }
    if (!eligible) Text("Requires a GitHub repository in Sources, the Dependency topic and Allow investigations.")
}

@Composable
private fun EarlierAlerts(
    available: Boolean,
    draft: InsightReliability,
    edit: (InsightReliability) -> Unit,
) {
    draft.predictiveAlerts?.let { selected ->
        Toggle(
            "Allow earlier deadline alerts",
            selected,
            (available && draft.planning) || selected,
            "Set aside room in your alert limit and warn you when it’s time to start. " +
                "Uses schedule conflicts, effort and travel time. Requires Flag schedule conflicts.",
        ) { edit(draft.copy(predictiveAlerts = it)) }
    }
}

@Composable
internal fun FeedbackLearning(
    settings: InsightSettings,
    draft: InsightReliability,
    edit: (InsightReliability) -> Unit,
) {
    val eligible = settings.status.available && settings.preferences.personalize
    Toggle(
        "Learn from outcomes",
        draft.learnOutcomes,
        eligible || draft.learnOutcomes,
        "Keep topic and source feedback for up to 30 days, including requests for fewer alerts. " +
            "This does not enable any new notifications.",
    ) { edit(draft.copy(learnOutcomes = it)) }
    draft.learnBehavior?.let { selected ->
        Toggle(
            "Learn from my activity",
            selected,
            eligible || selected,
            "Keep snoozes, dismissals, early resolutions and prompt investigations for up to 30 days. " +
                "Repeated actions can change the order of routine insights. Your alert permissions stay the same.",
        ) { edit(draft.copy(learnBehavior = it)) }
    }
    if (!eligible) Text("Turn on Adapt to my feedback in Additional permissions first.")
    Text("Use Give feedback on an insight. Review suggestions and reset feedback in Goals & learning.")
    Text("The separate seven-day Remember feedback setting stays unchanged.")
}

@Composable
private fun NumericField(
    label: String,
    value: Int,
    range: IntRange,
    change: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            if (it.length <= 5 && it.all(Char::isDigit)) {
                text = it
                change(it.toIntOrNull() ?: -1)
            }
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = value !in range,
        supportingText = { Text("Range ${range.first}–${range.last}") },
        singleLine = true,
    )
}
