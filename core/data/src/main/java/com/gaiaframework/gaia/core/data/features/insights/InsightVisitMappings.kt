package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.model.insights.InsightCatchUp
import com.gaiaframework.gaia.core.model.insights.InsightQuietOptions
import com.gaiaframework.gaia.core.model.insights.InsightQuietReport
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.QuietDecision
import com.gaiaframework.gaia.core.model.insights.QuietReason
import com.gaiaframework.gaia.core.network.dto.insights.InsightCatchUpDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightQuietOptionsDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightQuietReportDto
import com.gaiaframework.gaia.core.network.dto.insights.QuietReasonDto

internal fun InsightCatchUpDto.toDomain(scope: InsightScope): InsightCatchUp {
    // An acknowledgement covers the whole server snapshot. Never silently drop rows from it.
    val mixed = items.any { it.projectId != scope.projectId || it.assistantId != scope.assistantId || it.state != "active" }
    val invalidSize = items.size > 30 || remaining < 0
    if (mixed || invalidSize || items.distinctBy { it.id }.size != items.size) {
        throw InsightFailure(InsightIssue.Unavailable)
    }
    return InsightCatchUp(items.map { it.toDomain() }, lastVisitAt, asOf, checkpoint, remaining)
}

internal fun InsightQuietOptions.toDto() = InsightQuietOptionsDto(quietStart, quietEnd, dailyLimit, level, toast, push, voice)

private fun List<QuietReasonDto>.reasons() = map { QuietReason(it.code, it.label, it.count) }

internal fun InsightQuietReportDto.toDomain() =
    InsightQuietReport(
        asOf,
        QuietDecision(eligible, reasons.reasons()),
        preview?.let { QuietDecision(it.eligible, it.reasons.reasons()) },
    )
