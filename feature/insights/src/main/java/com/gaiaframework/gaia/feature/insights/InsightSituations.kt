package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.GoalRelation
import com.gaiaframework.gaia.core.model.insights.InsightSituation
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones
import com.gaiaframework.gaia.core.model.insights.LinkDecision
import com.gaiaframework.gaia.core.model.insights.SituationLink
import com.gaiaframework.gaia.core.model.insights.SituationRelationship
import java.time.ZoneId

internal fun LazyListScope.situationList(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
    save: (ContinuityChange) -> Unit,
    goals: () -> Unit,
) {
    val situations = state.continuity?.situations.orEmpty()
    if (situations.isEmpty()) {
        item {
            SectionTitle("No situations yet")
            Text("Add a goal to follow its progress and review related insights here.")
            OutlinedButton(goals) { Text("View goals") }
        }
        return
    }
    items(situations, key = { "situation:${it.id}" }) { situation ->
        SituationCard(situation, state, dispatch, save)
    }
}

@Composable
private fun SituationCard(
    situation: InsightSituation,
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
    save: (ContinuityChange) -> Unit,
) {
    val (managed, visible) = situation.links.partition { it.relationship.inManagement }
    val zone = InsightTimeZones.resolve(state.zoneName)
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SituationOverview(situation, state)
            ExploreGoal(state, situation.id, dispatch)
            val render: @Composable (SituationLink) -> Unit = { link ->
                val cited = situation.outlook?.evidenceIds?.contains(link.itemId) == true
                LinkRow(link, state, dispatch, cited) { decision, relation ->
                    save(ContinuityChange.Link(situation.id, link.itemId, decision, link.itemRevision, relation))
                }
            }
            visible.forEach { render(it) }
            if (managed.isNotEmpty()) {
                ExpandSection("Manage links", situation.title) {
                    SupportingText("Link another insight or let GAIA reconsider an excluded one.")
                    managed.forEach { render(it) }
                }
            }
            if (situation.history.isNotEmpty()) {
                ExpandSection("History", situation.title) {
                    situation.history.forEach { event ->
                        HorizontalDivider()
                        SupportingText(event.at.atDestination(zone))
                        Text(event.detail)
                    }
                }
            }
        }
    }
}

private fun String.atDestination(zone: ZoneId?) = zone?.let { instant()?.inZone(it) } ?: this

@Composable
private fun SituationOverview(
    situation: InsightSituation,
    state: InsightsUiState,
) {
    val zone = InsightTimeZones.resolve(state.zoneName)
    SectionTitle(situation.title)
    SupportingText("Updated ${situation.updatedAt.atDestination(zone)}")
    Text(situation.summary)
    val outlook = situation.outlook
    if (outlook != null) {
        SituationOutlook(outlook, situation.title, state.zoneName, state.continuity?.workSchedule?.summary())
    } else {
        situation.plan?.let { SituationNote("Plan", it) }
    }
    situation.investigation?.let { SituationNote("Investigation", it) }
}

@Composable
private fun SituationNote(
    heading: String,
    detail: String,
) {
    Text(heading, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Text(detail, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun SupportingText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun ExpandSection(
    label: String,
    context: String,
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    TextButton(
        { expanded = !expanded },
        Modifier.semantics {
            contentDescription = "$label for $context"
            stateDescription = if (expanded) "Expanded" else "Collapsed"
        },
    ) {
        Text(label)
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
    }
    if (expanded) content()
}

@Composable
private fun LinkRow(
    link: SituationLink,
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
    cited: Boolean,
    decide: (LinkDecision, GoalRelation?) -> Unit,
) {
    val relationship = link.relationship
    var excluding by remember(link, state.continuity?.revision) { mutableStateOf(false) }
    HorizontalDivider()
    RelationshipDetails(link, cited)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            { dispatch(InsightsAction.Open(link.itemId)) },
            Modifier.semantics { contentDescription = "Review ${link.title}" },
            enabled = !state.busy && state.detail?.id != link.itemId,
        ) { Text("Review insight") }
        if (link.editable()) {
            RelationChooser(link, !state.busy) { decide(LinkDecision.Confirm, it) }
        }
        link.actions().forEach { decision ->
            val label = decision.label(relationship)
            TextButton(
                { if (decision == LinkDecision.Exclude) excluding = true else decide(decision, null) },
                Modifier.semantics { contentDescription = "$label for ${link.title}" },
                enabled = !state.busy,
            ) { Text(label) }
        }
    }
    if (excluding) {
        ConfirmRemoval(
            "Exclude link?",
            "GAIA will keep “${link.title}” out of this situation until you restore it. The original insight stays in Insights.",
            !state.busy,
            { excluding = false },
        ) { decide(LinkDecision.Exclude, null) }
    }
}

@Composable
private fun RelationshipDetails(
    link: SituationLink,
    cited: Boolean,
) {
    val relationship = link.relationship.label()
    val label =
        when {
            link.needsReview -> "Evidence changed · review required"
            cited -> "Plan evidence · $relationship"
            else -> relationship
        }
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    Text(link.title, style = MaterialTheme.typography.titleSmall)
    link.relation?.let {
        SupportingText(if (link.needsReview) "Previous relationship · ${it.description()}" else it.description())
    }
    if (link.reason.isNotBlank() && !link.reason.trimEnd('.').equals(relationship, ignoreCase = true)) {
        SupportingText(link.reason)
    }
}

private fun SituationLink.editable() = itemRevision != null && relationship != SituationRelationship.Excluded

private fun SituationLink.actions() = if (editable()) relationship.decisions - LinkDecision.Confirm else relationship.decisions

private fun SituationRelationship.label() =
    when (this) {
        SituationRelationship.Verified -> "Verified link"
        SituationRelationship.Confirmed -> "Linked by you"
        SituationRelationship.Suggested -> "Possible link"
        SituationRelationship.Excluded -> "Excluded"
        SituationRelationship.Available -> "Available to link"
    }

private fun LinkDecision.label(relationship: SituationRelationship) =
    when (this) {
        LinkDecision.Confirm -> if (relationship == SituationRelationship.Available) "Link insight" else "Confirm link"
        LinkDecision.Exclude -> "Exclude"
        LinkDecision.Restore -> "Restore link"
    }
