package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationStatus
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import kotlinx.coroutines.launch
import java.time.ZoneId

private val categories =
    listOf(
        "commitment",
        "dependency",
        "meeting",
        "follow_up",
        "failure",
        "trend",
        "automation",
        "conflict",
        "device",
        "recommendation",
    )
internal val levels = listOf("minimal", "balanced", "proactive", "custom")
internal val localTime = Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")

@Composable
internal fun InsightSettingsPanel(
    settings: InsightSettings,
    state: InsightsUiState,
    listState: LazyListState,
    dispatch: (InsightsAction) -> Unit,
    navigate: (String, String?) -> Unit,
) {
    val prefs = settings.preferences
    val busy = state.busy
    val save: (InsightPreferences) -> Unit = { dispatch(InsightsAction.Save(it)) }
    val available = settings.status.available
    LazyColumn(state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Overview(settings, state, dispatch, save) }
        if (!prefs.enabled) {
            item { Text("Enable Insights to choose topics and sources. Alerts and voice offers require separate permission.") }
            item { ClearHistory(!busy, dispatch) }
            return@LazyColumn
        }
        item { SettingsLinks(listState, available) }
        item { DeliveryPanel(settings, state, save, navigate) }
        item { SourcePanel(settings, !busy, save, navigate) }
        item {
            if (available) {
                SchedulePanel(settings, !busy, save)
            } else {
                SectionTitle("Schedule paused by server")
                if (prefs.briefingTime != null) {
                    OutlinedButton({ save(prefs.copy(briefingTime = null)) }, enabled = !busy) { Text("Turn off scheduled briefing") }
                }
            }
        }
        item { CategoryPanel(prefs, !busy, available, save) }
        item { FeaturePanel(settings, !busy, save) }
        if (available && !settings.previewOnly) item { HistoryPanel(state, dispatch) }
        item { ClearHistory(!busy, dispatch) }
    }
}

@Composable
private fun Overview(
    settings: InsightSettings,
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
    save: (InsightPreferences) -> Unit,
) {
    val prefs = settings.preferences
    val available = settings.status.available
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EnableInsights(prefs, !state.busy && (available || prefs.enabled), save)
            Text("GAIA checks only sources you allow. Fresh chats and calls are excluded.")
            WorkerStatus(settings)
            if (prefs.enabled) {
                PreviewMode(settings, !state.busy, save)
                Toggle(
                    "Pause checks",
                    prefs.paused,
                    !state.busy && (available || !prefs.paused),
                    "Stop checks and alerts across your account. Keep your permissions and history.",
                ) { save(prefs.copy(paused = it)) }
                if (available) TextButton({ dispatch(InsightsAction.Diagnostics) }, enabled = !state.busy) { Text("Check activity") }
            }
        }
    }
}

@Composable
private fun SettingsLinks(
    list: LazyListState,
    available: Boolean,
) {
    val coroutine = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        FlowRow(maxItemsInEachRow = if (maxWidth >= 500.dp) 4 else 2, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Delivery", "Sources", "Schedule", "Topics").forEachIndexed { index, name ->
                OutlinedButton({ coroutine.launch { list.scrollToItem(index + 2) } }, Modifier.weight(1f)) { Text(name) }
            }
        }
    }
    val saving = if (available) "Switches save immediately. Use Save schedule for time changes." else "You can still remove permissions."
    Text(saving, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun EnableInsights(
    prefs: InsightPreferences,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    var confirm by remember(prefs.revision) { mutableStateOf(false) }
    Toggle("Enable insights", prefs.enabled, enabled) {
        if (it) save(prefs.copy(enabled = true)) else confirm = true
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Turn off Insights?") },
            text = {
                Text(
                    "This deletes insights, goals, history and permissions. Memories, tasks and watchers stay. " +
                        "Pause checks instead to keep goals and settings.",
                )
            },
            confirmButton = {
                TextButton({
                    confirm = false
                    save(prefs.copy(enabled = false))
                }, enabled = enabled) { Text("Turn off Insights") }
            },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun WorkerStatus(settings: InsightSettings) {
    val status = settings.status
    val worker =
        when {
            !status.available -> "This server has disabled Insights. You can still turn off Insights or clear history."
            settings.previewOnly -> settings.previewMessage()
            status.running -> "Worker running"
            else -> "Worker unavailable"
        }
    val queue = status.oldestDueSeconds?.let { " · Oldest pending check $it s" }.orEmpty()
    Text(worker + queue, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun CategoryPanel(
    prefs: InsightPreferences,
    enabled: Boolean,
    available: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    SectionTitle("How often should GAIA speak up?")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        levels.forEach { level ->
            FilterChip(
                prefs.level == level,
                { save(prefs.copy(level = level)) },
                { Text(level.titleCase()) },
                enabled =
                    enabled && available,
            )
        }
    }
    SectionTitle("What to watch for")
    Text(
        "Choose a topic and allow its sources in Sources and access. Commitments can use saved or learned memory. " +
            "Meeting reminders need calendar access. Repository checks need a specific repository.",
        style = MaterialTheme.typography.bodyMedium,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        categories.forEach { kind ->
            val selected = kind in prefs.categories
            FilterChip(selected, {
                val updated = if (selected) prefs.categories - kind else prefs.categories + kind
                save(prefs.copy(categories = updated))
            }, { Text(if (kind == "commitment") "Commitments" else kind.titleCase()) }, enabled = enabled && (available || selected))
        }
    }
}

@Composable
private fun SourcePanel(
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
    navigate: (String, String?) -> Unit,
) {
    val preferences = settings.preferences
    SectionTitle("Sources and access")
    Text("Choose what GAIA can read. Each allowed project or assistant has its own inbox. Switch inboxes using the menu above the list.")
    DateQuestions(settings, enabled, save)
    Text(
        "Connect accounts in Integrations, then allow each calendar, repository or linked device here. Connecting alone grants no access.",
        style = MaterialTheme.typography.bodyMedium,
    )
    settings.sources.forEach { source ->
        val selected = source.id in preferences.sources
        val label = if (source.kind in setOf("project", "assistant")) "${source.kind.titleCase()} · ${source.label}" else source.label
        val canGrant = settings.status.available && source.kind != "unavailable"
        Toggle(label, selected, enabled && (canGrant || selected), source.description) { allowed ->
            val sources = if (allowed) preferences.sources + source.id else preferences.sources - source.id
            save(preferences.copy(sources = sources))
        }
    }
    val missing = preferences.sources - settings.sources.map { it.id }.toSet()
    missing.forEachIndexed { index, id ->
        Toggle("Unavailable source ${index + 1}", true, enabled, "Turn off to withdraw access.") {
            save(preferences.copy(sources = preferences.sources - id))
        }
    }
    if (settings.sources.isEmpty()) Text("No sources available.")
    FlowRow {
        TextButton({ navigate("memory", null) }) { Text("Memory") }
        TextButton({ navigate("identity", null) }) { Text("Identity") }
        TextButton({ navigate("integrations", null) }) { Text("Integrations") }
    }
}

@Composable
private fun FeaturePanel(
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    val prefs = settings.preferences
    SectionTitle("Additional permissions")
    val available = settings.status.available
    Toggle("Adapt to my feedback", prefs.personalize, enabled && (available || prefs.personalize)) { save(prefs.copy(personalize = it)) }
    FeedbackReflections(settings, enabled, save)
    val allowModel = enabled && (available && settings.status.modelEnabled || prefs.model)
    Toggle(
        "Allow model analysis",
        prefs.model,
        allowModel,
        "GAIA may send allowed evidence to the configured model to rank alerts. Model-assisted Runs require separate review.",
    ) {
        save(prefs.copy(model = it))
    }
    InvestigationControls(settings, enabled, save)
    settings.status.modelRequestCeiling?.let { ModelBudget(prefs, it, enabled, available, save) }
}

private val InsightSettings.investigationDescription
    get() =
        if (status.continuityEnabled) {
            "Manual searches require confirmation and conversation recall. " +
                "Background checks are a separate choice in Goals & learning."
        } else {
            "Search related evidence after confirmation. Requires conversation recall."
        }

@Composable
private fun InvestigationControls(
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    val prefs = settings.preferences
    val available = settings.status.available
    Toggle(
        "Allow investigations",
        prefs.investigate,
        enabled && (available || prefs.investigate),
        settings.investigationDescription,
    ) {
        save(prefs.copy(investigate = it))
    }
    val canInvestigate = prefs.enabled && prefs.investigate && "recall" in prefs.sources
    if (canInvestigate && prefs.semantic != null) {
        Toggle(
            "Semantic search in investigations",
            prefs.semantic == true,
            enabled && (available || prefs.semantic == true),
            "When you confirm an investigation, the first 180 characters of the summary may go to the configured embedding provider.",
        ) { save(prefs.copy(semantic = it)) }
    }
}

@Composable
private fun DeliveryPanel(
    settings: InsightSettings,
    state: InsightsUiState,
    save: (InsightPreferences) -> Unit,
    navigate: (String, String?) -> Unit,
) {
    val prefs = settings.preferences
    val notify = settings.alertsAvailable
    val speak = settings.voiceAvailable

    fun allowed(
        available: Boolean,
        selected: Boolean,
    ) = !state.busy && (available || selected)

    SectionTitle("Where updates appear")
    Text("Updates go to your private Insights inbox without starting a chat. Only Personal updates can alert you.")
    Text(
        "Choose in-app alerts or push to also see time-sensitive updates under the notification bell.",
        style = MaterialTheme.typography.bodyMedium,
    )
    DeliveryNotice(settings, notify)
    Toggle("In-app alerts", prefs.toast, allowed(notify, prefs.toast), "Show a short message while GAIA is open.") {
        save(prefs.copy(toast = it))
    }
    val available = notify && state.pushStatus != PushRegistrationStatus.UNAVAILABLE
    val message = if (notify) pushDescription(state.pushStatus) else null
    Toggle("Push notifications", prefs.push, allowed(available, prefs.push), message) {
        save(prefs.copy(push = it))
    }
    val voice = if (speak) "Offer to review an update during a quiet moment in a supported call." else "Voice offers are paused."
    Toggle("Voice offers", prefs.voice, allowed(speak, prefs.voice), voice) {
        save(prefs.copy(voice = it))
    }
    TextButton({ navigate("notifications", null) }) { Text("Manage notifications") }
    AvailabilityControls(settings, !state.busy, save)
    if (notify) {
        Text("In Schedule, set a briefing time to group eligible updates. Leave it blank for no scheduled briefing.")
    }
}

private fun pushDescription(status: PushRegistrationStatus) =
    when (status) {
        PushRegistrationStatus.UNAVAILABLE -> "Push isn't available for this build or server. The inbox still works."
        PushRegistrationStatus.REGISTERED -> "This device is registered. Notifications hide private details."
        PushRegistrationStatus.DISABLED -> "Check the app's notification settings and Android permissions for this device."
        PushRegistrationStatus.ERROR -> "Registration failed. Check this device's notification settings."
        else -> "Notifications hide private details and require Android permission."
    }

private fun validTimes(
    start: String,
    end: String,
    briefing: String,
): Boolean {
    val briefingValid = briefing.isEmpty() || localTime.matches(briefing)
    return localTime.matches(start) && localTime.matches(end) && briefingValid
}

@Composable
private fun SchedulePanel(
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    val prefs = settings.preferences
    val ceiling = settings.status.notificationCeiling ?: 100
    var zone by remember(prefs.timeZone) { mutableStateOf(prefs.timeZone) }
    var from by remember(prefs.quietStart) { mutableStateOf(prefs.quietStart) }
    var to by remember(prefs.quietEnd) { mutableStateOf(prefs.quietEnd) }
    var briefing by remember(prefs.briefingTime) { mutableStateOf(prefs.briefingTime.orEmpty()) }
    var limit by remember(prefs.dailyLimit, ceiling) { mutableStateOf(prefs.dailyLimit.coerceIn(0, ceiling).toString()) }
    val validTime = validTimes(from, to, briefing)
    val validZone = remember(zone) { zone in ZoneId.getAvailableZoneIds() || zone == "UTC" }
    val updated =
        prefs.copy(
            timeZone = zone,
            quietStart = from,
            quietEnd = to,
            briefingTime = briefing.ifEmpty { null },
            dailyLimit = limit.toIntOrNull() ?: -1,
        )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Quiet hours and briefing")
        Text("Quiet hours and the daily limit affect alerts. You can still review your inbox.")
        ScheduleField("Time zone", zone, validZone) { zone = it }
        TextButton({ zone = ZoneId.systemDefault().id }) { Text("Use device time zone") }
        ScheduleField("Quiet from (HH:mm)", from, localTime.matches(from)) { from = it }
        ScheduleField("Quiet until (HH:mm)", to, localTime.matches(to)) { to = it }
        ScheduleField("Briefing time (HH:mm)", briefing, briefing.isEmpty() || localTime.matches(briefing)) { briefing = it }
        ScheduleField("Daily interruption limit (0–$ceiling)", limit, updated.dailyLimit in 0..ceiling) { limit = it }
        Text("Zero turns off alerts. Your inbox stays available unless you use preview mode.", style = MaterialTheme.typography.bodySmall)
        ScheduleErrors(validTime, validZone)
        val valid = validTime && validZone && updated.dailyLimit in 0..ceiling
        Button({ save(updated) }, enabled = enabled && valid && updated != prefs) { Text("Save schedule") }
    }
}

@Composable
private fun ScheduleErrors(
    validTime: Boolean,
    validZone: Boolean,
) {
    if (!validTime) Text("Use a 24-hour time such as 22:00. Leave the briefing blank to turn it off.")
    if (!validZone) Text("Use a time zone such as America/New_York or select your device time zone.")
}

@Composable
internal fun ScheduleField(
    label: String,
    value: String,
    valid: Boolean,
    edit: (String) -> Unit,
) {
    OutlinedTextField(value, edit, modifier = Modifier.fillMaxWidth(), label = { Text(label) }, isError = !valid, singleLine = true)
}

@Composable
private fun ClearHistory(
    enabled: Boolean,
    dispatch: (InsightsAction) -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    OutlinedButton({ confirm = true }, enabled = enabled) { Text("Clear insight history", color = MaterialTheme.colorScheme.error) }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Clear insight history?") },
            text = { Text("This clears your insight history across devices and scopes. It cannot be undone.") },
            confirmButton = {
                TextButton({
                    confirm = false
                    dispatch(InsightsAction.ClearHistory)
                }, enabled = enabled) { Text("Clear history") }
            },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun Toggle(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    description: String? = null,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Switch, onValueChange = change).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked, null, enabled = enabled)
    }
}
