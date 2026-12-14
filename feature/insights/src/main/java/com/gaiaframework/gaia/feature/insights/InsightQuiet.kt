package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightQuietOptions
import com.gaiaframework.gaia.core.model.insights.InsightQuietReport
import com.gaiaframework.gaia.core.model.insights.QuietDecision

@Composable
internal fun QuietPage(
    state: InsightsUiState,
    prefs: InsightPreferences,
    dispatch: (InsightsAction) -> Unit,
) {
    val report = state.report ?: return
    val scroll = rememberScrollState()
    val editor = rememberScrollState()
    val maximum = state.settings?.status?.notificationCeiling ?: 100
    var draft by remember(state.scope, prefs, maximum) { mutableStateOf(QuietDraft(prefs, maximum)) }
    val matches = state.simulation == draft.options()
    LaunchedEffect(state.simulation) {
        if (state.simulation != null) scroll.animateScrollTo(0)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val controls: @Composable () -> Unit = {
            QuietEditor(draft, state.busy, { draft = it }, dispatch)
        }
        if (maxWidth >= 800.dp) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(scroll).padding(16.dp)) {
                    QuietResults(state.scopeName, report, matches)
                }
                Column(Modifier.weight(1f).verticalScroll(editor).padding(16.dp)) { controls() }
            }
        } else {
            Column(Modifier.verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                QuietResults(state.scopeName, report, matches)
                controls()
            }
        }
    }
}

@Composable
private fun QuietResults(
    scope: String,
    report: InsightQuietReport,
    matches: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("$scope · ${report.asOf.readableTime()}", style = MaterialTheme.typography.labelLarge)
        QuietDecisionCard("Current settings", report.current, false)
        report.preview?.takeIf { matches }?.let { QuietDecisionCard("Preview", it, true) }
    }
}

@Composable
private fun QuietDecisionCard(
    title: String,
    decision: QuietDecision,
    preview: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { if (preview) liveRegion = LiveRegionMode.Polite },
        color = if (preview) colors.tertiaryContainer else colors.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            val count =
                when (decision.eligible) {
                    0 -> "No insights"
                    1 -> "1 insight"
                    else -> "${decision.eligible} insights"
                }
            Text("$count could interrupt you now.", style = MaterialTheme.typography.bodyLarge)
            decision.reasons.forEach { reason ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(reason.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    if (reason.count > 0) {
                        Text(reason.count.toString(), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

private data class QuietDraft(
    val prefs: InsightPreferences,
    val maximum: Int,
    val limit: String = prefs.dailyLimit.coerceIn(0, maximum).toString(),
) {
    val valid get() = localTime.matches(prefs.quietStart) && localTime.matches(prefs.quietEnd) && limit.toIntOrNull() in 0..maximum

    fun options() =
        InsightQuietOptions(
            quietStart = prefs.quietStart,
            quietEnd = prefs.quietEnd,
            dailyLimit = limit.toIntOrNull(),
            level = prefs.level,
            toast = prefs.toast,
            push = prefs.push,
            voice = prefs.voice,
        )
}

@Composable
private fun QuietEditor(
    draft: QuietDraft,
    busy: Boolean,
    edit: (QuietDraft) -> Unit,
    dispatch: (InsightsAction) -> Unit,
) {
    val prefs = draft.prefs
    val focus = LocalFocusManager.current

    fun update(next: InsightPreferences) = edit(draft.copy(prefs = next))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Try different settings", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text("Preview only. Nothing will be saved or sent. Server and device restrictions still apply.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            levels.forEach { level ->
                FilterChip(prefs.level == level, { update(prefs.copy(level = level)) }, { Text(level.titleCase()) })
            }
        }
        Text("Quiet hours · ${prefs.timeZone}", style = MaterialTheme.typography.titleSmall)
        QuietHours(prefs, ::update)
        ScheduleField("Daily limit (0–${draft.maximum})", draft.limit, draft.limit.toIntOrNull() in 0..draft.maximum) {
            edit(draft.copy(limit = it))
        }
        Toggle("In-app alerts", prefs.toast, true) { update(prefs.copy(toast = it)) }
        Toggle("Push notifications", prefs.push, true) { update(prefs.copy(push = it)) }
        Toggle("Voice offers", prefs.voice, true) { update(prefs.copy(voice = it)) }
        Button({
            focus.clearFocus()
            dispatch(InsightsAction.Simulate(draft.options()))
        }, Modifier.fillMaxWidth(), enabled = !busy && draft.valid) { Text("Preview changes") }
    }
}

@Composable
private fun QuietHours(
    prefs: InsightPreferences,
    update: (InsightPreferences) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 320.dp * LocalDensity.current.fontScale
        FlowRow(
            maxItemsInEachRow = if (stacked) 1 else 2,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                ScheduleField("From (HH:mm)", prefs.quietStart, localTime.matches(prefs.quietStart)) {
                    update(prefs.copy(quietStart = it))
                }
            }
            Column(Modifier.weight(1f)) {
                ScheduleField("Until (HH:mm)", prefs.quietEnd, localTime.matches(prefs.quietEnd)) {
                    update(prefs.copy(quietEnd = it))
                }
            }
        }
    }
}
