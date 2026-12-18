package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.GoalOutlook
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones
import com.gaiaframework.gaia.core.model.insights.OutlookStatus
import com.gaiaframework.gaia.core.model.insights.PlannedMilestone
import java.time.ZoneId

internal val OutlookStatus.label
    get() =
        when (this) {
            OutlookStatus.OnTrack -> "On track"
            OutlookStatus.AtRisk -> "At risk"
            OutlookStatus.Behind -> "Behind"
            OutlookStatus.Uncertain -> "Uncertain"
        }

private val GoalOutlook.summaryIncludesStart
    get() = summary.startsWith("Start by ") || summary.startsWith("Estimated latest start")

@Composable
internal fun SituationOutlook(
    outlook: GoalOutlook,
    title: String,
    timeZone: String,
    hours: String?,
) {
    val account = InsightTimeZones.resolve(timeZone)
    val zone = account ?: ZoneId.of("UTC")
    if (account == null) {
        Text(
            "This device can’t display $timeZone. Target and milestone times below use UTC. Choose a named zone or UTC.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
    Forecast(outlook, zone)
    if (outlook.next.isNotBlank()) {
        Text("Suggested next step", style = MaterialTheme.typography.titleSmall)
        Text(outlook.next, style = MaterialTheme.typography.bodyMedium)
    }
    if (outlook.facts.isNotEmpty() || outlook.risks.isNotEmpty()) {
        ExpandSection("Evidence and risks", title) {
            OutlookReasons("Observed", outlook.facts)
            OutlookReasons("Possible risks", outlook.risks)
        }
    }
    if (outlook.milestones.isNotEmpty()) {
        ExpandSection("Estimated schedule", title) {
            Text(listOfNotNull(hours, timeZone).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            if (account == null) Text("Milestones · UTC", style = MaterialTheme.typography.labelLarge)
            outlook.milestones.forEach { MilestoneWindow(it, zone) }
        }
    }
}

@Composable
private fun Forecast(
    outlook: GoalOutlook,
    zone: ZoneId,
) {
    val colors = MaterialTheme.colorScheme
    val risk = outlook.status == OutlookStatus.AtRisk || outlook.status == OutlookStatus.Behind
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (risk) colors.errorContainer else colors.secondaryContainer,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Forecast · ${outlook.status.label}", style = MaterialTheme.typography.titleSmall)
            Text(outlook.summary, style = MaterialTheme.typography.bodyMedium)
            if (!outlook.summaryIncludesStart) {
                outlook.startBy?.instant()?.let { Text("Start by ${it.inZone(zone)}", style = MaterialTheme.typography.labelLarge) }
            }
            outlook.targetAt?.instant()?.let { Text("Target · ${it.inZone(zone)} ($zone)", style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun OutlookReasons(
    label: String,
    values: List<String>,
) {
    if (values.isEmpty()) return
    Text(label, style = MaterialTheme.typography.titleSmall)
    values.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun MilestoneWindow(
    step: PlannedMilestone,
    zone: ZoneId,
) {
    val from = step.startAt?.instant()?.inZone(zone)
    val until = step.finishAt?.instant()?.inZone(zone)
    HorizontalDivider()
    Text("${step.label} · ${step.minutes} min", style = MaterialTheme.typography.titleSmall)
    val range =
        when {
            from != null && until != null -> "$from – $until"
            until != null -> "Finish by $until"
            from != null -> "Start by $from"
            else -> "No time allocated"
        }
    Text(range, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
