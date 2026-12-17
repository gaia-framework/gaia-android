package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.GoalRelation
import com.gaiaframework.gaia.core.model.insights.InsightSituation
import com.gaiaframework.gaia.core.model.insights.LinkDecision
import com.gaiaframework.gaia.core.model.insights.SituationEvent
import com.gaiaframework.gaia.core.model.insights.SituationLink
import com.gaiaframework.gaia.core.model.insights.SituationRelationship
import com.gaiaframework.gaia.core.network.dto.insights.InsightSituationDto
import com.gaiaframework.gaia.core.network.dto.insights.SituationLinkDto
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

private val safeId = Regex("[A-Za-z0-9_-]{1,160}")
private val relationships = SituationRelationship.entries.associateBy { it.name.lowercase() }

internal fun InsightSituationDto.toSituation(): InsightSituation? {
    if (!safeId.matches(id)) return null
    val mappedLinks = links.mapNotNull { it.toLink() }.distinctBy { it.itemId }
    return InsightSituation(
        id,
        title,
        summary,
        updatedAt,
        mappedLinks,
        history.map { SituationEvent(it.at, it.detail) },
        plan?.takeIf(String::isNotBlank),
        investigation?.takeIf(String::isNotBlank),
        outlook?.toOutlook(mappedLinks),
    )
}

private fun SituationLinkDto.toLink(): SituationLink? {
    val kind = relationships[relationship] ?: return null
    if (!safeId.matches(itemId)) return null
    val typed = GoalRelation.entries.find { it.wire == relation }
    return SituationLink(itemId, title, reason, kind, itemRevision, typed, needsReview)
}

internal fun JsonObjectBuilder.saveLink(change: ContinuityChange.Link) {
    if (!safeId.matches(change.id) || !safeId.matches(change.itemId)) throw InsightFailure(InsightIssue.Rejected)
    put("action", "situation_link")
    put("id", change.id)
    put("itemId", change.itemId)
    put("decision", change.decision.name.lowercase())
    change.itemRevision?.let { put("itemRevision", it) }
    change.relation?.let {
        if (change.decision != LinkDecision.Confirm || change.itemRevision == null) throw InsightFailure(InsightIssue.Rejected)
        put("relation", it.wire)
    }
}
