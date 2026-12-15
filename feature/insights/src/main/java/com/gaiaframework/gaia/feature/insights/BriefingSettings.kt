package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.insights.BriefingLength
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.InsightContinuity
import com.gaiaframework.gaia.core.model.insights.InsightEvaluation
import com.gaiaframework.gaia.core.model.insights.InsightSettings

@Composable
internal fun SpokenBriefingSettings(
    current: InsightContinuity,
    state: InsightsUiState,
    save: (ContinuityChange) -> Unit,
) {
    val settings = state.settings ?: return
    val allowed = settings.preferences.voice && settings.voiceAvailable
    val enabled = current.spokenBriefings ?: return
    Toggle("Spoken briefings", enabled, !state.busy && (allowed || enabled), settings.briefingHint()) {
        save(ContinuityChange.Settings(spokenBriefings = it))
    }
    val selected = current.briefingLength ?: return
    if (enabled) BriefingLengthChoices(selected, !state.busy && allowed, save)
}

private fun InsightSettings.briefingHint() =
    when {
        !status.voiceEnabled -> "This server has paused voice offers and spoken briefings."
        previewOnly -> "Spoken briefings are paused in preview mode."
        !preferences.voice -> "Requires Voice offers in Insights delivery settings. Unavailable during Fresh calls."
        else -> "GAIA asks before reading personal updates aloud in a supported call. Fresh calls are excluded."
    }

@Composable
private fun BriefingLengthChoices(
    selected: BriefingLength,
    enabled: Boolean,
    save: (ContinuityChange) -> Unit,
) {
    Text("Briefing length", style = MaterialTheme.typography.labelLarge)
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BriefingLength.entries.forEach { value ->
            FilterChip(
                selected = selected == value,
                onClick = { if (value != selected) save(ContinuityChange.Settings(briefingLength = value)) },
                label = { Text(value.name) },
                enabled = enabled,
            )
        }
    }
}

@Composable
internal fun FeedbackReview(
    feedback: InsightEvaluation,
    destination: String,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Feedback review · $destination")
            Text("Last ${feedback.days} days", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(feedback.summary)
            if (feedback.rated > 0) {
                Text("${feedback.helpful} of ${feedback.rated} ratings marked helpful", style = MaterialTheme.typography.titleSmall)
            }
            if (feedback.previousRated > 0) {
                Text(
                    "Previous ${feedback.days} days · ${feedback.previousHelpful} of ${feedback.previousRated} helpful",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                "Incorrect · ${feedback.inaccurate}   Bad timing · ${feedback.mistimed}\n" +
                    "Reported missed · ${feedback.missed}   Dismissed · ${feedback.dismissed}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (feedback.advice.isNotBlank()) Text(feedback.advice, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Based on your feedback. Unrated updates don’t indicate whether GAIA was right.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
