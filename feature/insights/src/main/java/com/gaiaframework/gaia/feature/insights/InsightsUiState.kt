package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationStatus
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightCatchUp
import com.gaiaframework.gaia.core.model.insights.InsightContinuity
import com.gaiaframework.gaia.core.model.insights.InsightDiagnostics
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightFeedback
import com.gaiaframework.gaia.core.model.insights.InsightGroup
import com.gaiaframework.gaia.core.model.insights.InsightHistoryPreview
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightPreview
import com.gaiaframework.gaia.core.model.insights.InsightQuietOptions
import com.gaiaframework.gaia.core.model.insights.InsightQuietReport
import com.gaiaframework.gaia.core.model.insights.InsightReceipt
import com.gaiaframework.gaia.core.model.insights.InsightReminder
import com.gaiaframework.gaia.core.model.insights.InsightResponse
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.model.insights.PlanningReview
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

data class InsightDestination(
    val scope: InsightScope = InsightScope(),
    val id: String? = null,
    val settings: Boolean = false,
)

enum class InsightReviewPage(
    val label: String,
) {
    Updates("Since my last visit"),
    Goals("Goals & learning"),
    Quiet("Why was GAIA quiet?"),
}

internal enum class GoalsSection(
    val label: String,
) {
    Goals("Goals"),
    Situations("Situations"),
    Learning("Learning & feedback"),
}

data class InsightsUiState(
    val scope: InsightScope = InsightScope(),
    val feed: InsightFeed = InsightFeed.Inbox,
    val settingsOpen: Boolean = false,
    val reviewDelivery: Boolean = false,
    val reviewPage: InsightReviewPage? = null,
    val updates: InsightCatchUp? = null,
    val continuity: InsightContinuity? = null,
    val planningForm: PlanningForm? = null,
    val planningReview: PlanningReview? = null,
    val planningError: String? = null,
    val briefingGroups: List<InsightGroup> = emptyList(),
    val report: InsightQuietReport? = null,
    val simulation: InsightQuietOptions? = null,
    val settings: InsightSettings? = null,
    val items: List<Insight> = emptyList(),
    val next: String? = null,
    val detail: Insight? = null,
    val preview: InsightPreview? = null,
    val receipt: InsightReceipt? = null,
    val diagnostics: InsightDiagnostics? = null,
    val history: InsightHistoryPreview? = null,
    val busy: Boolean = false,
    val pushStatus: PushRegistrationStatus = PushRegistrationStatus.IDLE,
    val notice: String? = null,
    val error: String? = null,
) {
    val enabled get() = settings?.preferences?.enabled == true
    val collecting get() = enabled && settings?.status?.available == true && !settings.previewOnly && !settings.preferences.paused
    val scopeName get() =
        listOfNotNull(
            scope.projectId?.let { label("project:$it") ?: "Project" },
            scope.assistantId?.let { label("assistant:$it") ?: "Assistant" },
        ).joinToString(" · ").ifEmpty { "Personal" }

    private fun label(id: String) = settings?.sources?.find { it.id == id }?.label
}

sealed interface InsightsAction {
    data class Plan(
        val form: PlanningForm?,
    ) : InsightsAction

    data class Evaluate(
        val form: PlanningForm,
    ) : InsightsAction

    data object Reload : InsightsAction

    data object CheckNow : InsightsAction

    data object More : InsightsAction

    data object ClearHistory : InsightsAction

    data object Diagnostics : InsightsAction

    data object PreviewHistory : InsightsAction

    data class ImportHistory(
        val ids: Set<String>,
    ) : InsightsAction

    data object Back : InsightsAction

    data object Settings : InsightsAction

    data object ReviewDelivery : InsightsAction

    data class ShowReview(
        val page: InsightReviewPage,
    ) : InsightsAction

    data class ChangeContinuity(
        val scope: InsightScope,
        val revision: Long,
        val change: ContinuityChange,
    ) : InsightsAction

    data class MarkReviewed(
        val checkpoint: String,
    ) : InsightsAction

    data class Simulate(
        val options: InsightQuietOptions,
    ) : InsightsAction

    data class Confirm(
        val previewId: String,
    ) : InsightsAction

    data class SelectFeed(
        val feed: InsightFeed,
    ) : InsightsAction

    data class SelectScope(
        val scope: InsightScope,
    ) : InsightsAction

    data class Open(
        val id: String,
    ) : InsightsAction

    data class Save(
        val preferences: InsightPreferences,
    ) : InsightsAction

    data class ChangeDelivery(
        val id: String,
        val revision: Long,
        val response: InsightResponse,
    ) : InsightsAction

    data class Respond(
        val id: String,
        val revision: Long,
        val feedback: InsightFeedback,
        val snoozeHours: Long? = null,
    ) : InsightsAction

    data class Preview(
        val id: String,
        val revision: Long,
        val action: String,
        val reminder: InsightReminder? = null,
    ) : InsightsAction
}

internal fun String.instant(): Instant? = runCatching { Instant.parse(this) }.getOrNull()

internal fun String.readableTime(): String =
    instant()?.let {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(it)
    } ?: "Unknown time"

internal fun String.titleCase(): String = replace('_', ' ').replaceFirstChar { it.titlecase() }

internal fun Insight.inScope(scope: InsightScope) = projectId == scope.projectId && assistantId == scope.assistantId

internal fun InsightsUiState.closeTopLayer() =
    when {
        history != null -> copy(history = null)
        diagnostics != null -> copy(diagnostics = null)
        preview != null -> copy(preview = null)
        receipt != null -> copy(receipt = null)
        settingsOpen -> copy(settingsOpen = false, settings = settings?.destinationsOnly())
        else -> copy(settingsOpen = false, detail = null)
    }

internal fun InsightSettings.destinationsOnly(): InsightSettings {
    val granted = preferences.sources.toSet()
    return copy(sources = sources.filter { (it.kind == "project" || it.kind == "assistant") && it.id in granted })
}

internal fun InsightsUiState.scopeChoices(): List<Pair<String, InsightScope>> {
    val choices = settings?.destinationsOnly()?.sources.orEmpty()
    val project = scope.projectId?.let { id -> choices.find { it.id == "project:$id" } }
    val assistant = scope.assistantId?.let { id -> choices.find { it.id == "assistant:$id" } }
    return buildList {
        choices.forEach { source ->
            val id = source.id.substringAfter(':')
            if (source.kind == "project") {
                add("Project · ${source.label}" to InsightScope(projectId = id))
                if (assistant != null) add("${source.label} · ${assistant.label}" to InsightScope(id, scope.assistantId))
            } else {
                add("Assistant · ${source.label}" to InsightScope(assistantId = id))
                if (project != null && source != assistant) add("${project.label} · ${source.label}" to InsightScope(scope.projectId, id))
            }
        }
    }
}
