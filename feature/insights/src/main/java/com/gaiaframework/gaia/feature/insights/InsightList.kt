package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightScope

@Composable
internal fun InsightList(
    state: InsightsUiState,
    listState: LazyListState,
    dispatch: (InsightsAction) -> Unit,
) {
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("inbox-controls") {
            InboxGuide(state, dispatch)
        }
        if (!state.offerSetup) {
            item { InboxControls(state, dispatch) }
        }
        if (InsightReviewPage.entries.any(state::canShow)) {
            item { VisitShortcuts(state, dispatch) }
        }
        if (!state.collecting) return@LazyColumn
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InsightFeed.entries.forEach { feed ->
                    FilterChip(
                        state.feed == feed,
                        { dispatch(InsightsAction.SelectFeed(feed)) },
                        { Text(feed.name) },
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                    )
                }
            }
        }
        if (state.feed == InsightFeed.Briefing) catchUpGroups(state.briefingGroups, state, dispatch)
        if (state.showEmptyInbox()) {
            item {
                Text(state.feed.emptyMessage(), style = MaterialTheme.typography.bodyLarge)
            }
        }
        items(state.items, key = { "insight-${it.id}" }) { item ->
            InsightCard(item, state.detail?.id == item.id, !state.busy) { dispatch(InsightsAction.Open(item.id)) }
        }
        if (state.next != null) {
            item {
                OutlinedButton({ dispatch(InsightsAction.More) }, enabled = !state.busy) { Text("Load more") }
            }
        }
    }
}

private fun InsightsUiState.showEmptyInbox() = items.isEmpty() && briefingGroups.isEmpty() && !busy && inboxNotice() == null

private fun InsightFeed.emptyMessage() =
    when (this) {
        InsightFeed.Inbox -> "No active insights in this inbox. Check activity in settings to see which sources have synced."
        InsightFeed.Briefing -> "No items for this briefing."
        InsightFeed.History -> "No past insights here."
    }

@Composable
private fun InboxControls(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ScopeMenu(state, dispatch)
        if (state.collecting && state.settings?.preferences?.needsSetup == false) {
            TextButton({ dispatch(InsightsAction.CheckNow) }, enabled = !state.busy) { Text("Check now") }
        }
    }
    state.inboxNotice()?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun ScopeMenu(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    var open by remember { mutableStateOf(false) }

    fun select(scope: InsightScope) {
        open = false
        dispatch(InsightsAction.SelectScope(scope))
    }
    Column {
        OutlinedButton({ open = true }, enabled = !state.busy) {
            Text(state.scopeName, Modifier.weight(1f, fill = false))
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Personal") }, { select(InsightScope()) })
            state.scopeChoices().forEach { (label, scope) ->
                DropdownMenuItem({ Text(label) }, { select(scope) })
            }
        }
    }
}

@Composable
internal fun InsightCard(
    item: Insight,
    selected: Boolean,
    enabled: Boolean,
    onOpen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    GaiaCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = if (selected) colors.surfaceContainerHigh else colors.surfaceContainerLow),
    ) {
        val action =
            if (selected) {
                Modifier
            } else {
                Modifier.clickable(
                    enabled = enabled,
                    onClickLabel = "Review evidence for ${item.title}",
                    role = Role.Button,
                    onClick = onOpen,
                )
            }
        Column(action.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InsightStatus(item) {
                Text(
                    listOfNotNull("New".takeUnless { item.read }, item.kind.titleCase()).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(item.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(item.why, style = MaterialTheme.typography.bodyMedium)
            item.investigation?.let {
                Text(
                    "Investigation · $it",
                    maxLines = 3,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            Text("${item.classification.titleCase()} · ${item.state.titleCase()}", style = MaterialTheme.typography.labelLarge)
            val source =
                item.evidence
                    .firstOrNull()
                    ?.label
                    ?.let { "$it · " }
                    .orEmpty()
            Text(
                "${source}Checked ${item.verifiedAt.readableTime()}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            EvidenceLink(selected)
        }
    }
}

@Composable
private fun EvidenceLink(selected: Boolean) {
    val color = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (selected) "Viewing evidence" else "Review evidence",
            Modifier.weight(1f),
            color = color,
            style = MaterialTheme.typography.labelLarge,
        )
        if (!selected) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = color)
    }
}
