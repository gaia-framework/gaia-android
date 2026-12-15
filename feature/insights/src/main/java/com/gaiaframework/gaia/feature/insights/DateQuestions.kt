package com.gaiaframework.gaia.feature.insights

import androidx.compose.runtime.Composable
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightSettings

@Composable
internal fun DateQuestions(
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    val prefs = settings.preferences
    val selected = prefs.clarifyDates ?: return
    val learned = "learned" in prefs.sources && settings.sources.any { it.id == "learned" && it.kind != "unavailable" }
    val commitments = "commitment" in prefs.categories
    val canEnable = settings.status.available && learned && commitments
    Toggle(
        "Ask about missing dates",
        selected,
        enabled && (canEnable || selected),
        "If a commitment has a time but no day, GAIA can ask “Which day?” in the same chat or call. " +
            "No alerts. Fresh chats and calls are excluded. " + dateRequirements(learned, commitments),
    ) { save(prefs.copy(clarifyDates = it)) }
}

private fun dateRequirements(
    learned: Boolean,
    commitments: Boolean,
): String =
    when {
        !learned && !commitments -> "Allow learned memory here and turn on Commitments in Topics."
        !learned -> "Allow learned memory here to use this with Commitments."
        !commitments -> "Turn on Commitments in Topics to use this with learned memory."
        else -> "Turning off learned memory or Commitments turns this off too."
    }
