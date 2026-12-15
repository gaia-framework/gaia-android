package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal fun InsightPreferences.insightZone() = InsightTimeZones.resolve(timeZone)

internal fun Instant.inZone(zone: ZoneId): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(zone).format(this)

internal fun InsightSettings.activeFocus(): String? {
    val until = preferences.focusUntil?.instant() ?: return null
    if (!until.isAfter(status.serverTime.instant() ?: Instant.now())) return null
    val zone = preferences.insightZone() ?: return until.toString()
    return "${until.inZone(zone)} ($zone)"
}

internal fun InsightSettings.previewMessage(): String =
    if (status.serverShadow == true || preferences.shadow != true) {
        "The server requires preview mode. The inbox, alerts and actions are off."
    } else {
        "Preview only is on. Turn it off in Controls to see your inbox and use actions."
    }

@Composable
internal fun PreviewMode(
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    val prefs = settings.preferences
    val preview = prefs.shadow ?: return
    Toggle(
        "Preview only",
        preview,
        enabled && (settings.status.available || preview),
        "Check allowed sources silently. Hide the inbox and turn off alerts and actions without changing your permissions.",
    ) { save(prefs.copy(shadow = it)) }
}

@Composable
internal fun FeedbackReflections(
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    val prefs = settings.preferences
    val selected = prefs.reflectOnFeedback ?: return
    val identity = "identity" in prefs.sources && settings.sources.any { it.id == "identity" && it.kind != "unavailable" }
    val canGrant = settings.status.available && prefs.personalize && identity
    Toggle(
        "Reflect on feedback",
        selected,
        enabled && (selected || canGrant),
        "With Adaptive Identity learning on, GAIA can turn your feedback into reflections you can review. " +
            "Requires Adapt to my feedback and Identity access in Sources.",
    ) { save(prefs.copy(reflectOnFeedback = it)) }
}

@Composable
internal fun DeliveryNotice(
    settings: InsightSettings,
    notify: Boolean,
) {
    when {
        settings.previewOnly -> Text(settings.previewMessage())
        !notify -> Text("The server has paused alerts and push notifications. You can still turn them off.")
        settings.status.notificationCeiling == 0 -> Text("The server’s daily alert limit is zero.")
        settings.preferences.dailyLimit == 0 -> Text("Alerts are off. Increase the daily limit in Schedule to allow them.")
    }
}

@Composable
internal fun AvailabilityControls(
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    val prefs = settings.preferences
    prefs.respectAvailability?.let { selected ->
        Toggle(
            "Wait until I’m available",
            selected,
            enabled && (settings.status.available || selected),
            "Defer alerts during connected meetings, active calls or when a linked device is busy. " +
                "Also wait if you just viewed the item. Only allowed sources are used.",
        ) { save(prefs.copy(respectAvailability = it)) }
    }
    if (prefs.respectAvailability != null || prefs.focusUntil != null) FocusControls(settings, enabled, save)
}

@Composable
private fun FocusControls(
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    val prefs = settings.preferences
    val zone = prefs.insightZone()
    val until = settings.activeFocus()
    val canPause = enabled && settings.status.available
    SectionTitle("Focus")
    Text(
        until?.let { "Alerts paused until $it." }
            ?: "Pause alerts without stopping checks. Tomorrow starts at midnight in ${prefs.timeZone}.",
        style = MaterialTheme.typography.bodyMedium,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1L, 4L).forEach { hours ->
            OutlinedButton({
                save(prefs.copy(focusUntil = Instant.ofEpochMilli(System.currentTimeMillis() + hours * 3_600_000L).toString()))
            }, enabled = canPause) { Text(if (hours == 1L) "1 hour" else "4 hours") }
        }
        if (zone != null) {
            OutlinedButton({
                val tomorrow =
                    Instant
                        .now()
                        .atZone(zone)
                        .toLocalDate()
                        .plusDays(1)
                save(prefs.copy(focusUntil = tomorrow.atStartOfDay(zone).toInstant().toString()))
            }, enabled = canPause) { Text("Until tomorrow") }
        }
        if (prefs.focusUntil != null) {
            OutlinedButton({ save(prefs.copy(focusUntil = null)) }, enabled = enabled) { Text("End focus") }
        }
    }
}
