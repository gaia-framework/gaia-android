package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.InsightReliability
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.model.insights.InsightSource

private const val PROJECT_PREFIX = "project:"

@Composable
internal fun PriorityList(
    draft: InsightReliability,
    edit: (InsightReliability) -> Unit,
) {
    var text by remember { mutableStateOf(draft.priorities.joinToString("\n")) }
    Text("Put your highest priorities first. They guide ranking within your existing sources and alert limits.")
    OutlinedTextField(
        value = text,
        onValueChange = { value ->
            text = value
            edit(draft.copy(priorities = value.lines().map { it.trim() }.filter { it.isNotBlank() }))
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("One priority per line") },
        placeholder = { Text("Release blockers\nUpcoming deadlines\nMeetings") },
        minLines = 4,
        maxLines = 10,
        isError = !draft.validPriorities(),
        supportingText = {
            Text("${draft.priorities.size}/10 · Up to 140 characters each. Use different phrases.")
        },
    )
    Text("Clear the list to let GAIA rank updates by urgency and relevance.")
}

@Composable
internal fun CriticalAlerts(
    settings: InsightSettings,
    draft: InsightReliability,
    edit: (InsightReliability) -> Unit,
) {
    val prefs = settings.preferences
    val selected = settings.sources.filter { it.id in prefs.sources && it.kind != "unavailable" }
    Text("A current, verified update is critical if its topic or primary source matches. Suggestions never qualify.")
    SectionTitle("Topics")
    if (prefs.categories.isEmpty()) Text("Choose topics in What to watch for first.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        prefs.categories.forEach { category ->
            val chosen = category in draft.criticalCategories
            FilterChip(
                chosen,
                { edit(draft.copy(criticalCategories = draft.criticalCategories.select(category, !chosen))) },
                { Text(category.titleCase()) },
                enabled = chosen || settings.status.available,
            )
        }
    }
    val sources = selected.filterNot { it.id.startsWith(PROJECT_PREFIX) || it.id.startsWith("assistant:") }
    SourceSelection("Critical sources", sources, draft.criticalSources, settings.status.available) {
        edit(draft.copy(criticalSources = it))
    }
    Text("Project alerts show a private preview. They don’t make every project update critical. Assistant inboxes stay separate.")
    val projects = selected.filter { it.kind == "project" && it.id.startsWith(PROJECT_PREFIX) }.map(::projectSource)
    SourceSelection("Project alerts", projects, draft.alertProjects, settings.status.available) { edit(draft.copy(alertProjects = it)) }
}

@Composable
private fun SourceSelection(
    title: String,
    sources: List<InsightSource>,
    chosen: List<String>,
    available: Boolean,
    change: (List<String>) -> Unit,
) {
    SectionTitle(title)
    if (sources.isEmpty()) Text("Choose access in Sources first.", style = MaterialTheme.typography.bodySmall)
    sources.forEach { source ->
        val checked = source.id in chosen
        Toggle(source.label, checked, checked || available) { change(chosen.select(source.id, it)) }
    }
    (chosen - sources.map { it.id }.toSet()).forEachIndexed { index, id ->
        Toggle("Unavailable source ${index + 1}", true, true, "Turn off to remove this selection.") { change(chosen - id) }
    }
}

private fun projectSource(source: InsightSource) = source.copy(id = source.id.removePrefix(PROJECT_PREFIX))

private fun List<String>.select(
    key: String,
    selected: Boolean,
) = if (selected) this + key else this - key
