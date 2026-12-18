package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.domain.features.ActivityIssue
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.ActivityHandoff
import com.gaiaframework.gaia.core.model.activity.ActivityItem
import com.gaiaframework.gaia.core.model.activity.ActivityPage
import com.gaiaframework.gaia.core.model.activity.ActivitySection
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.AssignmentCommand
import com.gaiaframework.gaia.core.model.activity.AssignmentDraft
import com.gaiaframework.gaia.core.model.activity.AssignmentReference
import com.gaiaframework.gaia.core.model.activity.AssignmentStep
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.model.activity.DelegationCapabilities
import com.gaiaframework.gaia.core.model.insights.InsightGoal
import com.gaiaframework.gaia.core.model.insights.InsightScope
import java.time.Instant
import java.time.temporal.ChronoUnit

class ActivityEntry(
    val id: String? = null,
    val input: ActivityInput? = null,
)

internal data class ActivityState(
    val section: ActivitySection = ActivitySection.Now,
    val filter: InsightScope? = null,
    val page: ActivityPage? = null,
    val capabilities: DelegationCapabilities? = null,
    val destinations: Destinations = Destinations(),
    val selected: String? = null,
    val assignment: Assignment? = null,
    val draft: Draft? = null,
    val shared: String? = null,
    val review: Review? = null,
    val handoff: ActivityHandoff? = null,
    val busy: Boolean = false,
    val stale: Boolean = true,
    val issue: ActivityIssue? = null,
    val notice: String? = null,
    val briefing: ActivityBriefing? = null,
    val panel: PlanningPanel? = null,
    val editor: PlanEditor = PlanEditor(),
    val refreshing: Boolean = false,
    val advice: AdviceReview? = null,
) {
    val canAct: Boolean get() = !busy && !stale
    val canRefresh: Boolean get() = draft == null || selected != null || stale || capabilities == null

    fun permits(command: AssignmentCommand?): Boolean {
        val policy = capabilities ?: return command != null && command !in setOf(AssignmentCommand.Authorize, AssignmentCommand.Approve)
        return when (command) {
            null -> assignment?.canStartWith(policy) == true
            AssignmentCommand.Authorize -> assignment?.authorizable(policy) == true
            AssignmentCommand.Approve -> assignment?.approvalAllowed(policy) == true
            else -> true
        }
    }

    val canDelegate: Boolean get() = !capabilities?.permissions.isNullOrEmpty()
    val visibleItems get() = page?.items.orEmpty().filter { filter == null || filter == it.scope }
    val canGoBack get() = review != null || draft != null || selected != null || handoff != null || panel != null
}

internal val checks =
    setOf(
        "manual",
        "appointment",
        "workspace",
        "wait",
        "checks",
        "asset",
        "artifact",
        "lock",
        "pr",
        "npm",
        "release",
        "consumer",
        "ready",
        "merged",
        "build",
        "sync",
        "dependency",
        "published",
        "patch",
        "provenance",
    )

private fun AssignmentStep.approvable(policy: DelegationCapabilities) =
    status == "pending" &&
        authorizedAt == null &&
        executionId == null &&
        label.isNotBlank() &&
        detail.isNotBlank() &&
        policy.canApprove(kind) &&
        (kind != "apply-patch" || !patch.isNullOrBlank())

private fun Assignment.canStartWith(policy: DelegationCapabilities): Boolean {
    if (!canStart || item.status != "proposed") return false
    val requested = policy.permissions.find { it.name.lowercase() == permission } ?: return false
    return when (requested) {
        DelegatedPermission.Selected, DelegatedPermission.Release -> false
        DelegatedPermission.Track, DelegatedPermission.Prepare -> steps.all { it.kind in checks }
        DelegatedPermission.Review -> steps.all { it.kind in checks || it.approvable(policy) }
    }
}

private fun Assignment.approvalAllowed(policy: DelegationCapabilities): Boolean {
    val next = steps.firstOrNull { it.status !in setOf("verified", "confirmed") } ?: return false
    return item.status == "review" &&
        next.approvable(policy) &&
        when (permission) {
            "review" -> true
            "release" -> next.kind in releaseVerbs
            "selected" -> next.kind == "remind" && policy.selectedReminders
            else -> false
        }
}

private fun Assignment.authorizable(policy: DelegationCapabilities): Boolean {
    if (personalReminder) return DelegatedPermission.Selected in policy.permissions
    if (permission != "release" || DelegatedPermission.Release !in policy.permissions) return false
    if (item.status != "proposed" || replaces != null || steps.none { it.kind in releaseVerbs }) return false
    return steps.all { it.releaseEligible(policy) }
}

private fun AssignmentStep.releaseEligible(policy: DelegationCapabilities) =
    when (kind) {
        "manual", "appointment" -> false
        in checks -> status == "pending"
        in releaseVerbs -> approvable(policy)
        else -> false
    }

internal val Assignment.personalReminder: Boolean
    get() =
        permission == "selected" &&
            item.status == "proposed" &&
            item.scope == InsightScope() &&
            steps.isNotEmpty() &&
            replaces == null &&
            steps.last().kind == "remind" &&
            steps.dropLast(1).all { it.kind in checks }

internal val ActivityItem.scope get() = InsightScope(projectId, assistantId)

internal data class Destinations(
    val projects: Map<String, String> = emptyMap(),
    val assistants: Map<String, String> = emptyMap(),
    val goals: List<InsightGoal> = emptyList(),
    val loading: Boolean = false,
    val incomplete: Boolean = false,
) {
    fun description(scope: InsightScope?): String =
        when {
            scope == null -> "All destinations"
            scope == InsightScope() -> "Personal"
            else ->
                listOfNotNull(
                    scope.projectId?.let { projects[it] ?: "Project · $it" },
                    scope.assistantId?.let { assistants[it] ?: "Assistant · $it" },
                ).joinToString(" · ")
        }
}

internal data class Draft(
    val scope: InsightScope,
    val objective: String = "",
    val checks: String = "",
    val permission: DelegatedPermission = DelegatedPermission.Track,
    val days: Int? = null,
    val goalId: String? = null,
    val replaces: AssignmentReference? = null,
    val changeLimit: Int? = null,
) {
    val steps get() =
        checks
            .lineSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .toList()

    fun link(goal: InsightGoal) =
        copy(
            objective = goal.title,
            goalId = goal.id,
            checks = goal.steps.filterNot { it.done }.joinToString("\n") { it.label },
        )

    // Keep the user’s cap while editing even when the current permission has no changes.
    val proposalLimit get() = changeLimit.takeIf { permission.canMakeChanges }

    fun toDraft(now: Instant) =
        AssignmentDraft(
            objective.trim(),
            permission,
            steps,
            days?.let { now.plus(it.toLong(), ChronoUnit.DAYS).toString() },
            scope.projectId,
            scope.assistantId,
            goalId,
            replaces,
            proposalLimit,
        )
}

internal val DelegatedPermission.canMakeChanges get() = this != DelegatedPermission.Track && this != DelegatedPermission.Prepare

// A confirmation is always about the snapshot that was on screen when review opened.
internal data class Review(
    val snapshot: Assignment,
    val command: AssignmentCommand?,
    val requestId: String,
)

internal val ActivityItem.route: String?
    get() {
        val safeId = Regex("[A-Za-z0-9_-]{1,160}")
        if (!sourceId.matches(safeId)) return null
        return when (source) {
            "task" -> "tasks"
            "goal" -> scope.activityInsightRoute("home")
            "insight" -> scope.activityInsightRoute("item/$sourceId")
            "workflow" -> "workflow-executions/$sourceId"
            "watcher" -> "watchers?watcher=$sourceId"
            "run" -> conversationId?.takeIf(safeId::matches)?.let { "chat/$it" }
            else -> null
        }
    }

internal fun InsightScope.activityInsightRoute(destination: String = "settings"): String =
    "activity-insights/${projectId.orEmpty()}/${assistantId.orEmpty()}/$destination"
