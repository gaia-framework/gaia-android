package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.model.insights.InsightSource
import com.gaiaframework.gaia.core.ui.GaiaCatalogSearch

@Composable
internal fun SourcePanel(
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
    navigate: (String, String?) -> Unit,
    refresh: () -> Unit,
) {
    SectionTitle("Sources and access")
    Text("Choose what GAIA can read. Each project or assistant you allow has a separate inbox.")
    Text(
        "Connect accounts in Integrations, then allow each calendar, repository or linked device here. Connecting alone grants no access.",
        style = MaterialTheme.typography.bodyMedium,
    )
    SourceChoices(settings, enabled, save, refresh)
    DateQuestions(settings, enabled, save)
    FlowRow {
        TextButton({ navigate("memory", null) }) { Text("Memory") }
        TextButton({ navigate("identity", null) }) { Text("Identity") }
        TextButton({ navigate("integrations", null) }) { Text("Integrations") }
    }
}

@Composable
private fun SourceChoices(
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
    refresh: () -> Unit,
) {
    val preferences = settings.preferences
    var query by remember { mutableStateOf("") }
    val term = query.trim()
    val matches = settings.sources.filter { it.label.contains(term, true) || it.kind.contains(term, true) }
    if (settings.sources.size > 5 || query.isNotEmpty()) {
        GaiaCatalogSearch(query, "Find a source", !enabled, { query = it }, refresh)
        Text(
            if (matches.isEmpty()) "No matching sources." else "${matches.size} shown · ${preferences.sources.size} allowed in total",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    matches.forEach { source -> SourceToggle(source, settings, enabled, save) }
    val missing = preferences.sources - settings.sources.map { it.id }.toSet()
    missing.forEachIndexed { index, id ->
        Toggle("Unavailable source ${index + 1}", true, enabled, "Turn off to withdraw access.") {
            save(preferences.copy(sources = preferences.sources - id))
        }
    }
    if (settings.sources.isEmpty() && query.isEmpty()) Text("No sources available.")
}

@Composable
private fun SourceToggle(
    source: InsightSource,
    settings: InsightSettings,
    enabled: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    val preferences = settings.preferences
    val selected = source.id in preferences.sources
    val label = if (source.kind in setOf("project", "assistant")) "${source.kind.titleCase()} · ${source.label}" else source.label
    val canGrant = settings.status.available && source.kind != "unavailable"
    Toggle(label, selected, enabled && (canGrant || selected), source.description) { allowed ->
        val sources = if (allowed) preferences.sources + source.id else preferences.sources - source.id
        save(preferences.copy(sources = sources))
    }
}
