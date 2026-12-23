package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.ConversationInspection
import com.gaiaframework.gaia.core.model.InspectionTurn
import com.gaiaframework.gaia.core.model.RunUsage
import com.gaiaframework.gaia.core.model.RunVersions
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun InspectConversationAction(id: String?) {
    val controller = LocalConversationInspector.current ?: return
    if (!id.isNullOrBlank()) {
        GaiaIconButton("Inspect conversation", Icons.Outlined.QueryStats, { controller.conversation(id) })
    }
}

@Composable
internal fun InspectConversationMenuItem(
    id: String,
    dismiss: () -> Unit,
) {
    val controller = LocalConversationInspector.current ?: return
    DropdownMenuItem(
        text = { Text("Inspect conversation") },
        leadingIcon = { Icon(Icons.Outlined.QueryStats, null) },
        onClick = {
            dismiss()
            controller.conversation(id)
        },
    )
}

@Composable
internal fun ConversationInspector(
    page: ConversationPage,
    state: InspectionState,
    controller: RunInspectorController,
    wide: Boolean,
) {
    // Retain the current page and scroll position while inspecting a run or its children.
    key(page.id, page.before.lastOrNull()) {
        val turnList = rememberLazyListState()
        val totalsList = rememberLazyListState()
        var expanded by remember { mutableStateOf(emptySet<String>()) }
        val summary = page.summary
        if (state.overview && summary != null) {
            val totals: LazyListScope.() -> Unit = {
                val title = if (page.before.isEmpty() && page.older == null) "Overview" else "Page ${page.before.size + 1}"
                val openTeam = if (state.enabled && !state.busy) controller::show else null
                conversationTotals(summary, title, expanded, openTeam) {
                    expanded = if (it in expanded) expanded - it else expanded + it
                }
            }
            val turns: LazyListScope.() -> Unit = { conversationTurns(page, summary, controller, state) }
            val padding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.weight(0.4f).testTag("conversation-totals"), totalsList, padding, content = totals)
                    VerticalDivider()
                    LazyColumn(Modifier.weight(0.6f).testTag("conversation-turns"), turnList, padding, content = turns)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize().testTag("conversation-turns"), turnList, padding) {
                    totals()
                    turns()
                }
            }
        }
    }
}

private fun LazyListScope.conversationTotals(
    page: ConversationInspection,
    title: String,
    expanded: Set<String>,
    openTeam: ((String) -> Unit)?,
    toggle: (String) -> Unit,
) {
    item { PageSummary(page, title) }
    if (page.turns.isEmpty()) return
    val teams = page.turns.mapNotNull { turn -> turn.team?.let { turn to it.label() } }
    if (teams.isNotEmpty()) {
        inspectionSection("Agent teams", expanded, toggle, teams.size) {
            item { Hint("Team turns on this page. Their usage is included in the totals.") }
            items(teams) { (turn, label) ->
                val action =
                    if (openTeam == null) {
                        Modifier
                    } else {
                        Modifier.clickable(role = Role.Button, onClickLabel = "Inspect team run") { openTeam(turn.runId) }
                    }
                Column(Modifier.fillMaxWidth().then(action).padding(vertical = 10.dp)) {
                    Hint(localDate(turn.createdAt))
                    Text(label, style = MaterialTheme.typography.titleSmall)
                    if (openTeam != null) Hint("Inspect team run")
                }
            }
        }
    }
    inspectionSection("Usage and cost", expanded, toggle) { item { Usage(page.usage) } }
    if (page.childRuns > 0) {
        inspectionSection("Subagent usage", expanded, toggle) {
            item {
                Hint("Already included in this page’s totals.")
                Usage(page.childUsage)
            }
        }
    }
    if (page.models.isNotEmpty()) {
        inspectionSection("By model", expanded, toggle, page.models.size) {
            items(page.models) {
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(it.model ?: "Model unavailable", style = MaterialTheme.typography.titleSmall)
                    Usage(it.usage)
                }
            }
        }
    }
}

@Composable
private fun PageSummary(
    page: ConversationInspection,
    title: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NumberTile(
                        "Turns",
                        page.turns.size
                            .toLong()
                            .number(),
                    )
                    NumberTile("Input tokens", page.usage.inputTokens.number())
                    NumberTile("Output tokens", page.usage.outputTokens.number())
                }
                Metric("Model switches", page.modelSwitches.number())
                Metric("Tool requests", page.toolCalls.number())
                Metric("Subagent runs", page.childRuns.number())
                CostSummary(page.usage)
            }
        }
        if (page.partial) Hint("Partial history. Some records are unavailable.")
        if ((page.usage.missingTokenReports ?: 0) > 0) Hint("Some token counts are missing from these totals.")
        if (page.turns.isNotEmpty()) {
            if (page.childRuns > 0) Hint("Subagent usage is included in the totals.")
            if (page.toolCalls > 0) Hint("Tool requests include declined requests.")
        }
    }
}

@Composable
private fun CostSummary(usage: RunUsage) {
    if (usage.reportedCostMicroUnits == null && usage.estimatedCostMicroUnits == null) return
    HorizontalDivider()
    Hint("Cost in micro-units")
    Metric("Reported", usage.reportedCostMicroUnits.number())
    Metric("Estimated", usage.estimatedCostMicroUnits.number())
}

private fun LazyListScope.conversationTurns(
    page: ConversationPage,
    summary: ConversationInspection,
    controller: RunInspectorController,
    state: InspectionState,
) {
    item {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Turns",
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            if (page.before.isNotEmpty() || page.older != null) {
                TextButton(onClick = { controller.page(false) }, enabled = !state.busy && page.before.isNotEmpty()) { Text("Newer") }
                TextButton(onClick = { controller.page(true) }, enabled = !state.busy && page.older != null) { Text("Older") }
            }
        }
        Hint(if (summary.turns.isEmpty()) "No retained turns on this page." else "Newest first · local time")
    }
    itemsIndexed(summary.turns, key = { _, entry -> entry.runId }) { index, entry ->
        val older = summary.turns.getOrNull(index + 1)
        TurnRow(entry, older, state.enabled && !state.busy) { controller.show(entry.runId) }
        HorizontalDivider()
    }
}

@Composable
private fun TurnRow(
    entry: InspectionTurn,
    older: InspectionTurn?,
    inspectable: Boolean,
    inspect: () -> Unit,
) {
    val action = if (inspectable) Modifier.clickable(role = Role.Button, onClickLabel = "Inspect run", onClick = inspect) else Modifier
    Row(Modifier.fillMaxWidth().then(action).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Hint(remember(entry.createdAt) { localDate(entry.createdAt) })
            Text(entry.model ?: "Model unavailable", style = MaterialTheme.typography.titleSmall)
            val elapsed =
                entry.completedAt
                    .since(entry.createdAt)
                    ?.let { " · ${it.durationLabel()}" }
                    .orEmpty()
            Text(
                entry.status.displayKey() + elapsed,
                style = MaterialTheme.typography.labelMedium,
                color = if (entry.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            val usage = entry.usage
            Hint("Tokens in ${usage.inputTokens.number()} · out ${usage.outputTokens.number()}")
            TurnActivity(entry)
            TurnCost(usage)
            val changes = remember(entry, older) { entry.changesSince(older) }
            if (changes.isNotEmpty()) Hint("Changed · " + changes.joinToString())
        }
        if (inspectable) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}

@Composable
private fun TurnActivity(entry: InspectionTurn) {
    Hint("Tool requests ${entry.toolCalls.number()} · subagent runs ${entry.childRuns.number()}")
    entry.team?.let { Hint("Team · ${it.label()}") }
    if (entry.inputContextTokens != null || entry.historyMessages != null) {
        Hint("Initial context ${entry.inputContextTokens.number()} tokens · ${entry.historyMessages.number()} messages")
    }
}

@Composable
private fun TurnCost(usage: RunUsage) {
    if (usage.estimatedCostMicroUnits != null || usage.reportedCostMicroUnits != null) {
        val reported = usage.reportedCostMicroUnits.number()
        val estimated = usage.estimatedCostMicroUnits.number()
        Hint("Micro-units · reported $reported · estimated $estimated")
    }
}

internal fun RunVersions.labels(): Map<String, String> =
    listOf(
        "Instructions" to instructions,
        "Tools" to tools,
        "Settings" to settings,
        "Agent" to agent,
        "Release" to release,
    ).mapNotNull { (label, id) -> id?.takeIf(String::isNotBlank)?.let { label to it } }.toMap()

internal fun InspectionTurn.changesSince(older: InspectionTurn?): List<String> {
    if (older == null) return emptyList()
    val previous = older.versions?.labels().orEmpty()
    return buildList {
        if (!model.isNullOrBlank() && !older.model.isNullOrBlank() && model != older.model) add("Model")
        versions?.labels()?.forEach { (label, id) -> if (label in previous && previous[label] != id) add(label) }
    }
}

private fun localDate(timestamp: String): String =
    runCatching {
        DateTimeFormatter
            .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withZone(ZoneId.systemDefault())
            .format(Instant.parse(timestamp))
    }.getOrDefault(timestamp)
