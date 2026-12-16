package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.activity.ActivityItem
import com.gaiaframework.gaia.core.model.activity.ActivitySection
import com.gaiaframework.gaia.core.model.insights.InsightScope
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun ActivityFeed(
    state: ActivityState,
    model: ActivityViewModel,
    scroll: LazyListState,
    navigate: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = scroll,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { FeedControls(state, model) }
        state.briefing?.let { item { BriefingCard(it, state, model, navigate) } }
        item { ActivityPolicy(state, model) }
        val page = state.page ?: return@LazyColumn
        if (page.partial.isNotEmpty()) {
            item { Supporting("Some sources are unavailable · ${page.partial.joinToString()}. Counts may be incomplete.") }
        }
        if (state.visibleItems.isEmpty() && state.issue == null) item { EmptyFeed(state, model, navigate) }
        state.groups().forEach { (group, rows) ->
            item { SectionTitle(group) }
            items(rows, key = { it.id }) { row -> ActivityRow(row, state, model, navigate) }
        }
        if (page.nextCursor != null) {
            item {
                OutlinedButton(onClick = { model.refresh(more = true) }, enabled = !state.busy) { Text("Load more") }
            }
        }
        item { Supporting("Last synced ${page.counts.asOf.localTime()}") }
    }
}

@Composable
private fun FeedControls(
    state: ActivityState,
    model: ActivityViewModel,
) {
    var claim by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActivitySection.entries.forEach { section ->
            FilterChip(
                selected = state.section == section,
                onClick = { model.browse(section) },
                enabled = !state.busy,
                label = { Text(section.name) },
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { filter = true }, enabled = !state.busy) {
            Text(state.destinations.description(state.filter))
        }
        if (state.canDelegate) {
            Button(onClick = { model.edit(Draft(state.filter ?: InsightScope())) }, enabled = state.canAct) { Text("Delegate") }
        }
        if (state.capabilities?.context == true) {
            TextButton(onClick = { claim = true }, enabled = state.canAct) { Text("Enter code") }
        }
    }
    if (filter) {
        DestinationPicker(state, true, { filter = false }) { scope ->
            filter = false
            model.browse(state.section, scope)
        }
    }
    if (claim) {
        ClaimDialog({ claim = false }) {
            claim = false
            model.claim(it)
        }
    }
}

@Composable
private fun ActivityRow(
    item: ActivityItem,
    state: ActivityState,
    model: ActivityViewModel,
    navigate: (String) -> Unit,
) {
    ActivityCard {
        ActivitySummary(item, state.destinations)
        val route = item.route
        when {
            item.source == "delegation" ->
                OutlinedButton(onClick = { model.open(item.sourceId) }, enabled = !state.busy) {
                    Text(if (item.needsYou) "Review" else "Details")
                }
            route != null -> OutlinedButton(onClick = { navigate(route) }) { Text("Open source") }
            else -> Supporting("Open the original service for details.")
        }
    }
}

@Composable
internal fun ActivitySummary(
    item: ActivityItem,
    destinations: Destinations,
) {
    Text("${item.source.label()} · ${destinations.description(item.scope)}", style = MaterialTheme.typography.labelLarge)
    Text(item.title, style = MaterialTheme.typography.titleMedium)
    val statusLabel = if (item.status == "review" && item.source == "delegation") "Awaiting your review" else item.status.label()
    Text(statusLabel, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    if (item.detail.isNotBlank()) Text(item.detail)
    if (item.total != null && item.total != 0 && item.done != null) Supporting("${item.done} of ${item.total} steps complete")
    item.nextCheckAt?.let { Supporting("Next check · ${it.localTime()}") }
    Supporting("Updated ${item.updatedAt.localTime()}")
}

@Composable
private fun EmptyFeed(
    state: ActivityState,
    model: ActivityViewModel,
    navigate: (String) -> Unit,
) {
    ActivityCard {
        SectionTitle(state.emptyLabel())
        if (state.section == ActivitySection.Now) {
            TextButton({ model.browse(ActivitySection.History) }) { Text("Recent work") }
        }
        if (state.section != ActivitySection.History) {
            TextButton({ navigate("watchers") }) { Text("Set up a watcher") }
        }
    }
}

private fun ActivityState.emptyLabel() =
    when {
        !page?.partial.isNullOrEmpty() -> "No results from available sources"
        filter != null -> "No matching work on this page"
        section == ActivitySection.History -> "No recent work"
        section == ActivitySection.Monitoring -> "No monitors yet"
        !briefing?.items.isNullOrEmpty() -> "No other work to show"
        else -> "Nothing needs you right now"
    }

internal fun ActivityState.groups(): Map<String, List<ActivityItem>> {
    if (section != ActivitySection.Now) return mapOf(section.name to visibleItems).filterValues { it.isNotEmpty() }
    val groups =
        visibleItems.groupBy {
            when {
                it.needsYou -> "Needs you"
                it.status == "paused" -> "Paused"
                it.status in setOf("waiting", "monitoring", "blocked") -> "Waiting"
                it.status in setOf("running", "working", "queued", "active") -> "Working"
                else -> "Other work"
            }
        }
    return listOf("Needs you", "Working", "Waiting", "Paused", "Other work")
        .mapNotNull { name -> groups[name]?.let { name to it } }
        .toMap()
}

internal fun String.label(): String = replace('_', ' ').replaceFirstChar { it.titlecase() }

internal fun String.localTime(fallback: String = "Time unavailable"): String =
    runCatching {
        DateTimeFormatter
            .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .format(Instant.parse(this).atZone(ZoneId.systemDefault()))
    }.getOrDefault(fallback)
