package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.FeedbackSignal
import com.gaiaframework.gaia.core.model.insights.GoalStep
import com.gaiaframework.gaia.core.model.insights.InsightContinuity
import com.gaiaframework.gaia.core.model.insights.InsightGoal
import com.gaiaframework.gaia.core.model.insights.InsightGroup
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSuggestion
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones
import com.gaiaframework.gaia.core.model.insights.WorkHours
import com.gaiaframework.gaia.core.model.insights.dailyInvestigationRange
import com.gaiaframework.gaia.core.model.insights.scheduleError
import com.gaiaframework.gaia.core.network.dto.insights.InsightContinuityDto
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal fun InsightContinuityDto.toDomain() =
    InsightContinuity(
        revision,
        rememberFeedback,
        smartCatchUp,
        backgroundInvestigations,
        reviewBehavior,
        goals.map { goal ->
            InsightGoal(
                goal.id,
                goal.title,
                goal.state,
                goal.steps.map { GoalStep(it.label, it.done, it.detail, it.minutes) },
                goal.matches.safeLinks(),
                goal.targetAt,
            )
        },
        signals.map { FeedbackSignal(it.id, it.kind, it.reason, it.expiresAt) },
        groups.map { InsightGroup(it.title, it.summary, it.itemIds.safeLinks(), it.urgent) },
        reflections,
        suggestions.map { InsightSuggestion(it.id, it.text, it.undo, it.effect, it.question, it.evidence) },
        situations?.mapNotNull { it.toSituation() }?.distinctBy { it.id },
        investigationLimit?.takeIf { it in dailyInvestigationRange },
        spokenBriefings,
        briefingLength?.toBriefingLength(),
        evaluation?.toEvaluation(),
        workSchedule?.map { WorkHours(it.day, it.start, it.end) }?.takeIf { it.scheduleError() == null }?.sortedBy { it.day },
        timeZone,
        contextualPlanning == true,
    )

private fun List<String>.safeLinks() = distinct().filter { it.matches(Regex("[A-Za-z0-9_-]{1,160}")) }

internal fun ContinuityChange.command(
    scope: InsightScope,
    revision: Long,
) = buildJsonObject {
    put("revision", revision)
    scope.projectId?.let { put("projectId", it) }
    scope.assistantId?.let { put("assistantId", it) }
    saveChange(this@command)
}

private fun JsonObjectBuilder.saveChange(change: ContinuityChange) {
    when (change) {
        is ContinuityChange.Settings -> saveSettings(change)
        is ContinuityChange.Link -> saveLink(change)
        is ContinuityChange.Suggestion -> {
            put("action", if (change.accept) "accept_suggestion" else "dismiss_suggestion")
            put("id", change.id)
        }
        is ContinuityChange.SaveGoal -> saveGoal(change)
        is ContinuityChange.DeleteGoal -> {
            put("action", "delete_goal")
            put("id", change.id)
        }
        is ContinuityChange.Reset -> {
            put("action", "reset")
            change.id?.let { put("id", it) }
        }
    }
}

private fun JsonObjectBuilder.saveSettings(change: ContinuityChange.Settings) {
    put("action", "settings")
    change.rememberFeedback?.let { put("rememberFeedback", it) }
    change.smartCatchUp?.let { put("smartCatchUp", it) }
    change.backgroundInvestigations?.let { put("backgroundInvestigations", it) }
    change.reviewBehavior?.let { put("reviewBehavior", it) }
    change.spokenBriefings?.let { put("spokenBriefings", it) }
    change.briefingLength?.let { put("briefingLength", it.name.lowercase()) }
    savePlanning(change)
}

private fun JsonObjectBuilder.savePlanning(change: ContinuityChange.Settings) {
    change.workSchedule?.let { saveHours(it) }
    change.timeZone?.let {
        if (InsightTimeZones.resolve(it) == null) throw InsightFailure(InsightIssue.Rejected)
        put("timeZone", it)
    }
    change.investigationLimit?.let {
        if (it !in dailyInvestigationRange) throw InsightFailure(InsightIssue.Rejected)
        put("investigationLimit", it)
    }
}

private fun JsonObjectBuilder.saveHours(hours: List<WorkHours>) {
    if (hours.scheduleError() != null) throw InsightFailure(InsightIssue.Rejected)
    putJsonArray("workSchedule") {
        hours.sortedBy { it.day }.forEach {
            addJsonObject {
                put("day", it.day)
                put("start", it.start)
                put("end", it.end)
            }
        }
    }
}

private fun JsonObjectBuilder.saveGoal(goal: ContinuityChange.SaveGoal) {
    if (!goal.valid) throw InsightFailure(InsightIssue.Rejected)
    put("action", "save_goal")
    goal.id?.let { put("id", it) }
    put("title", goal.title.trim())
    put("state", goal.state)
    if (goal.includePlanning || goal.targetAt != null) put("targetAt", goal.targetAt)
    putJsonArray("steps") {
        goal.steps.forEach { step ->
            addJsonObject {
                put("label", step.label.trim())
                put("done", !step.automatic && step.done)
                if (goal.includePlanning || step.minutes != null) put("minutes", step.minutes)
            }
        }
    }
}
