package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.RunUsage
import com.gaiaframework.gaia.core.model.TeamAllowance

internal fun LazyListScope.teamAccounting(
    view: TeamInspectionView,
    expanded: Set<String>,
    toggle: (String) -> Unit,
) {
    inspectionSection("Team usage and cost", expanded, toggle) {
        item {
            Hint("Totals include the lead and each retained descendant once. Worker and revision figures are subsets.")
            if (view.active) Hint("Team in progress. Refresh to update usage and costs.")
            if (view.partial) Hint("Partial coverage. Only retained usage is shown.")
            view.total?.let { TeamUsage("Team total", it) } ?: Hint("Team totals unavailable.")
            TeamUsage("Lead", view.lead)
        }
        items(view.byWorker.toList()) { (label, attempts) ->
            val roles = attempts.map { it.role }.distinct().joinToString()
            AssignmentUsage("$label · $roles", attempts)
        }
        if (view.revisions.isNotEmpty()) item { AssignmentUsage("Requested revisions", view.revisions) }
    }
    val allowances = view.team.allowances
    if (allowances.isNotEmpty()) {
        inspectionSection("Budget allowances", expanded, toggle, allowances.size) {
            item { Hint("Reservation limits for this team. A budget hold does not represent a charge.") }
            items(allowances) { Allowance(it) }
        }
    }
}

@Composable
internal fun AssignmentUsage(
    label: String,
    rows: List<AssignmentAttempt>,
) {
    TeamUsage("$label · ${rows.size.attemptCount()}", rows.knownUsage())
    if (rows.any { it.child == null }) Hint("Some child runs are missing. These figures are partial.")
}

@Composable
internal fun TeamUsage(
    label: String,
    usage: RunUsage,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Hint("Tokens in ${usage.inputTokens.number()} · out ${usage.outputTokens.number()}")
        Hint("Micro-units · reported ${usage.reportedCostMicroUnits.number()} · estimated ${usage.estimatedCostMicroUnits.number()}")
        if (usage.missingTokenReports != 0L || usage.unpriced != 0L) {
            Hint("Incomplete token reports ${usage.missingTokenReports.number()} · unpriced ${usage.unpriced.number()}")
        }
    }
}

@Composable
private fun Allowance(allowance: TeamAllowance) {
    val label = if (allowance.resource == "costMicroUnits") "Cost in micro-units" else allowance.resource.displayKey()
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Metric(label, "${allowance.remaining.number()} remaining")
        if (allowance.limit > 0) {
            LinearProgressIndicator(
                progress = { (allowance.used.toFloat() / allowance.limit).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Hint("${allowance.used.number()} of ${allowance.limit.number()} used")
    }
}
