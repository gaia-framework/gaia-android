package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationsPaused
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightCatchUp

@Composable
internal fun VisitShortcuts(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    val pages = InsightReviewPage.entries.filter(state::canShow)
    if (pages.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 226.dp * pages.size * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pages.forEach { VisitShortcut(it, !state.busy, dispatch, Modifier.weight(1f)) }
            }
        } else {
            GaiaCard(modifier = Modifier.fillMaxWidth()) {
                pages.forEachIndexed { index, page ->
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 52.dp))
                    VisitShortcut(page, !state.busy, dispatch, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun VisitShortcut(
    page: InsightReviewPage,
    enabled: Boolean,
    dispatch: (InsightsAction) -> Unit,
    modifier: Modifier,
) {
    val icon =
        when (page) {
            InsightReviewPage.Quiet -> Icons.Outlined.NotificationsPaused
            InsightReviewPage.Goals -> Icons.Outlined.Flag
            InsightReviewPage.Updates -> Icons.Outlined.History
        }
    Surface(
        onClick = { dispatch(InsightsAction.ShowReview(page)) },
        enabled = enabled,
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(page.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private enum class UpdateGroup(
    val title: String,
) {
    Urgent("Urgent"),
    Review("For review"),
    Suggestions("Suggestions"),
}

private fun Insight.group() =
    when {
        urgent -> UpdateGroup.Urgent
        classification == "suggestion" -> UpdateGroup.Suggestions
        else -> UpdateGroup.Review
    }

@Composable
internal fun UpdatesList(
    state: InsightsUiState,
    listState: LazyListState,
    dispatch: (InsightsAction) -> Unit,
) {
    val snapshot = state.updates ?: return
    val groups = snapshot.items.groupBy { it.group() }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { VisitSummary(state.scopeName, snapshot) }
        UpdateGroup.entries.forEach { group ->
            val rows = groups[group] ?: return@forEach
            item {
                Text(
                    "${group.title} · ${rows.size}",
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (group == UpdateGroup.Urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            items(rows, key = { it.id }) { item ->
                InsightCard(item, state.detail?.id == item.id, !state.busy) { dispatch(InsightsAction.Open(item.id)) }
            }
        }
        val checkpoint = snapshot.checkpoint
        if (checkpoint != null && snapshot.items.isNotEmpty()) {
            item {
                Text("Reviewing these updates leaves your inbox and unread count unchanged.", style = MaterialTheme.typography.bodySmall)
                Button({ dispatch(InsightsAction.MarkReviewed(checkpoint)) }, Modifier.fillMaxWidth(), enabled = !state.busy) {
                    Text("Mark updates reviewed")
                }
            }
        }
    }
}

@Composable
private fun VisitSummary(
    scope: String,
    snapshot: InsightCatchUp,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$scope · Updated ${snapshot.asOf.readableTime()}", style = MaterialTheme.typography.labelLarge)
        val since =
            snapshot.lastVisitAt?.let { "New or changed since ${it.readableTime()}." } ?: "Your first review includes active insights."
        Text(if (snapshot.items.isEmpty()) "You’re caught up." else since, style = MaterialTheme.typography.bodyLarge)
        if (snapshot.remaining > 0) {
            Text("${snapshot.remaining} more will appear after you review this batch.", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
