package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.gaia.core.model.insights.EstimateSource
import com.gaiaframework.gaia.core.model.insights.FitStatus
import com.gaiaframework.gaia.core.model.insights.InsightGoal
import com.gaiaframework.gaia.core.model.insights.PlanningReview
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun ExploreGoal(
    state: InsightsUiState,
    goalId: String,
    dispatch: (InsightsAction) -> Unit,
) {
    val current = state.continuity ?: return
    if (!current.contextualPlanning || current.goals.none { it.id == goalId && it.availableForPlanning }) return
    OutlinedButton({ dispatch(InsightsAction.Plan(state.beginPlan(goalId))) }, enabled = !state.busy) {
        Text("Explore a change")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlanningSheet(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    val form = state.planningForm?.takeIf { it.validFor(state) } ?: return
    val close = { dispatch(InsightsAction.Plan(null)) }
    val result = state.planningReview
    if (result is PlanningReview.Comparison) {
        val back = { dispatch(InsightsAction.Plan(form)) }
        Dialog(back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(
                    Modifier.safeDrawingPadding().padding(20.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(back) { Text("Try another change") }
                    Comparison(state, result)
                    Button(close) { Text("Done") }
                }
            }
        }
    } else {
        ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            key(result) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .imePadding()
                        .padding(horizontal = 20.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (result is PlanningReview.Next) {
                        NextResult(result, dispatch)
                        OutlinedButton({ dispatch(InsightsAction.Plan(form)) }) { Text("Try another time") }
                    } else {
                        PlanningInputs(state, form, dispatch)
                    }
                    TextButton(close) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun PlanningInputs(
    state: InsightsUiState,
    form: PlanningForm,
    dispatch: (InsightsAction) -> Unit,
) {
    val change: (PlanningForm) -> Unit = { dispatch(InsightsAction.Plan(it)) }
    val goals =
        state.continuity
            ?.goals
            .orEmpty()
            .filter { it.availableForPlanning }
    val goal = goals.find { it.id == form.goalId }
    if (goal == null) {
        SectionTitle("What can I get done?")
        Text("Choose a time window · " + state.scopeName)
        Text("This choice applies only to this request.", style = MaterialTheme.typography.bodySmall)
        WindowInputs(form, change)
        if (goals.isNotEmpty()) {
            ExpandSection("Focus on a goal", "Available time") {
                goals.forEach { candidate ->
                    FilterChip(form.focusGoalId == candidate.id, {
                        change(form.copy(focusGoalId = candidate.id.takeUnless { it == form.focusGoalId }))
                    }, { Text(candidate.title) })
                }
            }
        }
    } else {
        SectionTitle(goal.title)
        Text("Explore one change. Nothing will be saved.")
        ScenarioInputs(form, goal, goals, change)
    }
    val valid = form.query(Instant.now()) != null
    state.planningError?.let {
        Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Button({ dispatch(InsightsAction.Evaluate(form)) }, enabled = valid && !state.busy) {
        Text(if (goal == null) "Find a next step" else "Compare forecasts")
    }
}

@Composable
private fun WindowInputs(
    form: PlanningForm,
    change: (PlanningForm) -> Unit,
) {
    val preset = form.window == WindowChoice.Preset
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(15, 30, 60).forEach { amount ->
            FilterChip(
                preset && form.duration == amount,
                { change(form.copy(window = WindowChoice.Preset, minutes = amount.toString())) },
                { Text(if (amount == 60) "1 hour" else "$amount min") },
            )
        }
        WindowChoice.entries.filterNot { it == WindowChoice.Preset }.forEach { choice ->
            FilterChip(form.window == choice, { change(form.copy(window = choice)) }, { Text(choice.label) })
        }
    }
    when (form.window) {
        WindowChoice.Minutes -> MinutesInput(form.minutes) { change(form.copy(minutes = it)) }
        WindowChoice.Until -> TimeInput("Available until", form.start, form) { change(form.copy(start = it)) }
        WindowChoice.Automatic -> Text("GAIA will check how much time is free in your schedule.")
        WindowChoice.Preset -> Unit
    }
}

private fun InsightGoal.availableChanges(other: List<InsightGoal>) =
    ScenarioChoice.entries.filter { choice ->
        when (choice) {
            ScenarioChoice.Prioritize -> other.isNotEmpty()
            ScenarioChoice.Effort -> steps.any { !it.done }
            ScenarioChoice.Dependency -> steps.any { it.automatic && !it.done } && steps.any { !it.automatic && !it.done }
            else -> true
        }
    }

@Composable
private fun DependencyRequirement(form: PlanningForm) {
    if (form.scenario == ScenarioChoice.Dependency) {
        Text("Requires an unfinished milestone with a dependency GAIA is already tracking automatically.")
    }
}

@Composable
private fun ScenarioInputs(
    form: PlanningForm,
    goal: InsightGoal,
    goals: List<InsightGoal>,
    change: (PlanningForm) -> Unit,
) {
    val other = goals.filter { it.id != goal.id }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        goal.availableChanges(other).forEach { choice ->
            FilterChip(form.scenario == choice, { change(form.copy(scenario = choice)) }, { Text(choice.label) })
        }
    }
    DependencyRequirement(form)
    when (form.scenario) {
        ScenarioChoice.Effort -> {
            goal.steps.forEachIndexed { index, step ->
                if (!step.done) FilterChip(form.step == index + 1, { change(form.copy(step = index + 1)) }, { Text(step.label) })
            }
            MinutesInput(form.minutes) { change(form.copy(minutes = it)) }
        }
        ScenarioChoice.Prioritize ->
            other.forEach { item ->
                FilterChip(form.before == item.id, { change(form.copy(before = item.id)) }, { Text("Before " + item.title) })
            }
        else -> {
            TimeInput(form.scenario.label, form.start, form) { change(form.copy(start = it)) }
            if (form.scenario == ScenarioChoice.Busy) {
                TimeInput("Until", form.end, form) { change(form.copy(end = it)) }
                if (form.end <= form.start) Text("Choose an end after the start.")
            }
        }
    }
}

@Composable
private fun MinutesInput(
    value: String,
    change: (String) -> Unit,
) {
    val invalid = value.isNotEmpty() && value.toIntOrNull() !in 1..1440
    OutlinedTextField(
        value,
        { if (it.length <= 4 && it.all(Char::isDigit)) change(it) },
        label = { Text("Custom minutes") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = invalid,
        supportingText = { Text("1–1,440 minutes") },
    )
}

@Composable
private fun TimeInput(
    title: String,
    value: LocalDateTime,
    form: PlanningForm,
    change: (LocalDateTime) -> Unit,
) {
    val time = value.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))
    Text(title + " · " + time + " (" + form.zone + ")")
    val instant = value.toTarget(form.zone, null)?.instant()
    val now = Instant.now()
    if (instant == null) {
        Text("Choose an unambiguous time outside the clock change.")
    } else if (instant <= now) {
        Text("Choose a future time.")
    } else if (instant > form.horizon(now)) {
        Text(if (form.goalId == null) "Choose a time within 24 hours." else "Choose a time within six weeks.")
    }
    DateTimeFields(value) { change(it.withSecond(0).withNano(0)) }
}

private val EstimateSource.label
    get() =
        when (this) {
            EstimateSource.Owner -> "your estimate"
            EstimateSource.History -> "based on past work"
            EstimateSource.Default -> "default estimate"
        }

@Composable
private fun NextResult(
    result: PlanningReview.Next,
    dispatch: (InsightsAction) -> Unit,
) {
    val heading =
        when (result.status) {
            FitStatus.Recommended -> "Recommended next step"
            FitStatus.NoFit -> "Nothing fits this window"
            FitStatus.Uncertain -> "Not enough information"
        }
    Text(heading, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLarge)
    Text("Available · " + result.availableMinutes + " min")
    result.recommendation?.let { item ->
        SectionTitle(item.title)
        item.step?.let { Text(it) }
        Text("About " + item.estimatedMinutes + " min · " + item.estimateSource.label)
        Text(item.reason)
        item.itemId?.let { id ->
            OutlinedButton({
                dispatch(InsightsAction.Plan(null))
                dispatch(InsightsAction.Open(id))
            }) { Text("View insight") }
        }
    }
    Limitations(result)
}

@Composable
private fun Comparison(
    state: InsightsUiState,
    result: PlanningReview.Comparison,
) {
    val goal = state.continuity?.goals?.find { it.id == state.planningForm?.goalId }
    val before = result.current?.status?.label ?: "Unavailable"
    val after = result.proposed?.status?.label ?: "Unavailable"
    SectionTitle(goal?.title ?: "Forecast comparison")
    Text("Preview only · Nothing saved", style = MaterialTheme.typography.bodySmall)
    Text(result.assumption)
    Text(
        "Current · $before\nWith this change · $after",
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    listOf("Current" to result.current, "With this change" to result.proposed).forEach { (label, outlook) ->
        Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (outlook == null) {
            Text("Forecast unavailable")
        } else {
            SituationOutlook(outlook, label, state.zoneName, state.continuity?.workSchedule?.summary())
        }
    }
    if (result.affected.isNotEmpty()) SectionTitle("Other goals affected")
    result.affected.forEach { goal ->
        Text(goal.title)
        Text(goal.before.titleCase() + " → " + goal.after.titleCase())
    }
    Limitations(result)
}

@Composable
private fun Limitations(review: PlanningReview) {
    if (review.limitations.isNotEmpty()) SectionTitle("Limitations")
    review.limitations.forEach { Text(it) }
    Text("As of " + review.asOf.readableTime(), style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun TimeWindowAction(
    state: InsightsUiState,
    section: GoalsSection,
    dispatch: (InsightsAction) -> Unit,
) {
    if (state.continuity?.contextualPlanning == true && section != GoalsSection.Learning) {
        OutlinedButton({ dispatch(InsightsAction.Plan(state.beginPlan(null))) }, enabled = !state.busy) {
            Text("What can I get done?")
        }
    }
}
