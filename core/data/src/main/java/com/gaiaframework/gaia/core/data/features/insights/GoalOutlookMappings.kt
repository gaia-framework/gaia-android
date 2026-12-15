package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.model.insights.BriefingLength
import com.gaiaframework.gaia.core.model.insights.GoalOutlook
import com.gaiaframework.gaia.core.model.insights.InsightEvaluation
import com.gaiaframework.gaia.core.model.insights.OutlookStatus
import com.gaiaframework.gaia.core.model.insights.PlannedMilestone
import com.gaiaframework.gaia.core.model.insights.SituationLink
import com.gaiaframework.gaia.core.model.insights.SituationRelationship
import com.gaiaframework.gaia.core.network.dto.insights.GoalOutlookDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightEvaluationDto

internal fun String.toBriefingLength() = BriefingLength.entries.find { it.name.lowercase() == this }

internal fun GoalOutlookDto.toOutlook(links: List<SituationLink>): GoalOutlook {
    val allowed =
        links
            .filter {
                it.relationship == SituationRelationship.Verified || it.relationship == SituationRelationship.Confirmed
            }.map { it.itemId }
    val state =
        when (status) {
            "on_track" -> OutlookStatus.OnTrack
            "at_risk" -> OutlookStatus.AtRisk
            "behind" -> OutlookStatus.Behind
            else -> OutlookStatus.Uncertain
        }
    return GoalOutlook(
        state,
        summary,
        targetAt,
        startBy,
        milestones.map { PlannedMilestone(it.label, it.minutes, it.startAt, it.finishAt) },
        facts,
        risks,
        next,
        evidenceIds.distinct().filter { it in allowed },
    )
}

internal fun InsightEvaluationDto.toEvaluation(): InsightEvaluation? {
    val counts = listOf(helpful, inaccurate, mistimed, missed, dismissed, previousHelpful)
    if (days < 1 || counts.any { it < 0 }) return null
    if (helpful > rated || previousHelpful > previousRated) return null
    return InsightEvaluation(days, helpful, inaccurate, mistimed, missed, dismissed, previousHelpful, previousRated, rated, summary, advice)
}
