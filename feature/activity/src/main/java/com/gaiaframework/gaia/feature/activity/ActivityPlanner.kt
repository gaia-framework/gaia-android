package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityIssue
import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.model.activity.ActivityBriefing
import com.gaiaframework.gaia.core.model.activity.ActivitySection
import com.gaiaframework.gaia.core.model.activity.AdviceSource
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.AssignmentReference
import com.gaiaframework.gaia.core.model.activity.AssignmentRoutine
import com.gaiaframework.gaia.core.model.activity.BriefingAction
import com.gaiaframework.gaia.core.model.activity.GuidedPlan
import com.gaiaframework.gaia.core.model.activity.PlanningOptions
import com.gaiaframework.gaia.core.model.insights.InsightScope
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import java.time.ZoneId

internal enum class PlanningPanel(
    val heading: String,
) {
    Plan("Plan next steps"),
    Objectives("Ongoing objectives"),
    NewObjective("New objective"),
    Routines("Routines & learning"),
    Options("Planning preferences"),
    EditRoutine("Edit routine"),
    UseRoutine("Use routine"),
    Alerts("Assignment alerts"),
}

internal data class PreferenceChanges(
    val initial: PlanningOptions,
    val value: PlanningOptions,
)

internal data class PlanEditor(
    val title: String = "",
    val lines: String = "",
    val target: LocalDate? = null,
    val planId: String? = null,
    val insightGoalId: String? = null,
    val routine: RoutineDraft? = null,
    val preferences: PreferenceChanges? = null,
) {
    val steps get() =
        lines
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
    val targetAt get() =
        target
            ?.plusDays(1)
            ?.atStartOfDay(ZoneId.systemDefault())
            ?.minusSeconds(1)
            ?.toInstant()
            ?.toString()

    fun invalid(
        panel: PlanningPanel,
        maxSteps: Int,
    ): String? {
        val ongoing = panel == PlanningPanel.NewObjective
        val freeText = panel == PlanningPanel.Plan && planId == null
        val titleLimit = if (freeText) 500 else 200
        val limit = if (ongoing) 50 else maxSteps.coerceIn(1, 16)
        return invalidInput(titleLimit, limit)
    }

    private fun invalidInput(
        titleLimit: Int,
        limit: Int,
    ): String? =
        when {
            title.trim().length > titleLimit -> "Shorten the title to $titleLimit characters."
            steps.size > limit -> "Use up to $limit steps."
            steps.distinct().size != steps.size -> "Give each step a distinct description."
            target?.isBefore(LocalDate.now()) == true -> "Choose a target date today or later."
            steps.any { it.length > 300 } -> "Keep each step within 300 characters."
            steps.hasInvalidDependency() -> "Use each earlier step once. Only checks and private preparations can specify dependencies."
            else -> null
        }
}

private fun List<String>.hasInvalidDependency(): Boolean =
    withIndex().any { (index, line) ->
        val step = line.dependencies()
        val required = step.after ?: return@any false
        !step.supportsDependencies || required.any { it > index } || required.distinct().size != required.size
    }

internal val Assignment.canReplan get() = item.status in setOf("paused", "completed", "stopped", "failed", "expired")
internal val Assignment.reference get() = AssignmentReference(item.sourceId, item.revision)

internal suspend fun ActivityRepository.loadBriefing(state: ActivityState): ActivityState {
    val assignment = state.assignment
    // A paused assignment can resume elsewhere while its follow-up is still being edited.
    if (assignment != null && !assignment.canReplan && state.panel == null) return state.copy(briefing = null)
    if (assignment == null && state.section != ActivitySection.Now) return state.copy(briefing = null)
    val scope = assignment?.item?.scope ?: state.filter ?: InsightScope()
    return try {
        state.withBriefing(briefing(scope))
    } catch (failure: ActivityFailure) {
        state.withoutBriefing(failure.issue)
    }
}

private fun ActivityState.withoutBriefing(issue: ActivityIssue): ActivityState {
    // Optional discovery must never take down Activity on an older server.
    val hide = issue == ActivityIssue.Unsupported || issue == ActivityIssue.Unavailable
    return copy(
        briefing = null,
        panel = panel.takeUnless { hide },
        editor = if (hide) PlanEditor() else editor,
        notice = if (hide) notice else "Briefing unavailable. Refresh to try again.",
    )
}

private fun GuidedPlan?.editor() = this?.let { PlanEditor(it.title, it.steps.joinToString("\n"), planId = it.id) } ?: PlanEditor()

internal fun GuidedPlan.sourceChanged(latest: AssignmentReference?) = latest != null && latest.id == sourceId && latest.revision != revision

internal val ActivityState.canEditPlan get() = !busy || refreshing

internal val ActivityState.hasUnsavedEdits: Boolean
    get() =
        when (panel) {
            PlanningPanel.EditRoutine, PlanningPanel.UseRoutine -> editor.routine?.dirty == true
            PlanningPanel.Options -> editor.preferences?.let { it.initial != it.value } == true
            PlanningPanel.NewObjective -> editor != PlanEditor()
            PlanningPanel.Plan -> editor != briefing?.plan.editor()
            else -> false
        }

internal val ActivityState.planConflict get() = panel == PlanningPanel.Plan && briefing != null && editor.planId != briefing.plan?.id

internal fun ActivityState.withBriefing(next: ActivityBriefing): ActivityState {
    val updated = copy(briefing = next, stale = false)
    if (briefing != null && briefing.scope != next.scope) return updated.copy(panel = null, editor = PlanEditor())
    if (!updated.planConflict || hasUnsavedEdits) return updated
    return updated.copy(editor = next.plan.editor(), notice = "Your staged plan changed. Review the latest version.")
}

// Refreshes can overlap typing. A finished read may carry an older editor, even if it fetched the newest briefing.
internal fun ActivityState.preserveEdits(
    snapshot: ActivityState,
    current: ActivityState,
): ActivityState {
    if (!current.refreshing || current.editor == snapshot.editor) return this
    if (panel == null || panel != current.panel) return this
    if (briefing != null && briefing.scope != current.briefing?.scope) return this
    return copy(editor = current.editor)
}

internal class ActivityPlanner(
    private val repository: ActivityRepository,
    private val mutable: MutableStateFlow<ActivityState>,
    private val request: (Boolean, suspend (ActivityState) -> ActivityState) -> Unit,
) {
    fun askForAdvice(
        viewed: ActivityState,
        source: AdviceSource,
        exampleId: String? = null,
    ) {
        val briefing = viewed.briefing ?: return
        if (mutable.value != viewed || !viewed.canAsk(source)) return
        val previous = viewed.advice?.takeIf { it.source == source }?.result
        if (exampleId != null && previous?.examples?.any { it.assignmentId == exampleId } != true) return
        request(false) { current ->
            val review = AdviceReview(source, repository.advice(briefing, source))
            val details = if (review.result?.id == previous?.id) exampleId else null
            current.copy(advice = repository.loadEvidence(briefing, review, details))
        }
    }

    fun addCheck(viewed: ActivityState) {
        if (mutable.value != viewed || !viewed.canAct) return
        viewed.withSuggestedCheck()?.let(::edit)
    }

    fun open(panel: PlanningPanel) {
        val state = mutable.value
        if (!state.canAct || state.briefing == null) return
        val editor = if (panel == PlanningPanel.Plan) state.briefing.plan.editor() else PlanEditor()
        mutable.value = state.copy(advice = null, panel = panel, editor = editor, notice = null, issue = null)
    }

    fun openRoutine(
        routine: AssignmentRoutine,
        use: Boolean,
    ) {
        val state = mutable.value
        if (!state.canAct || state.briefing?.routines?.contains(routine) != true || routine.version == null) return
        val panel = if (use) PlanningPanel.UseRoutine else PlanningPanel.EditRoutine
        mutable.value = state.copy(advice = null, panel = panel, editor = PlanEditor(routine = RoutineDraft(routine)), notice = null)
    }

    fun close() {
        val state = mutable.value
        if (state.busy) return
        val panel =
            when (state.panel) {
                PlanningPanel.NewObjective -> PlanningPanel.Objectives
                PlanningPanel.EditRoutine, PlanningPanel.UseRoutine -> PlanningPanel.Routines
                else -> null
            }
        mutable.value = state.copy(advice = null, panel = panel, editor = PlanEditor(), notice = null)
    }

    fun edit(value: PlanEditor) {
        val state = mutable.value
        if (state.panel == null) return
        if (state.canEditPlan && !state.planConflict && state.editor.planId == value.planId) {
            mutable.value = state.copy(advice = null, editor = value, notice = null)
        }
    }

    // The Insights settings slot owns a separate, session-scoped model and only reads this destination.
    fun delivery(scope: InsightScope) {
        request(true) { repository.loadBriefing(it.copy(filter = scope)) }
    }

    fun change(
        snapshot: ActivityBriefing,
        action: BriefingAction,
    ) {
        val state = mutable.value
        if (!state.permitsChange(action, snapshot)) return
        request(false) { current ->
            try {
                val next = repository.updateBriefing(snapshot, action)
                current.applied(action, next)
            } catch (failure: ActivityFailure) {
                current.reconcile(failure.issue, action)
            }
        }
    }

    private suspend fun ActivityState.reconcile(
        reason: ActivityIssue,
        action: BriefingAction,
    ): ActivityState {
        // Do not repeat a POST after an uncertain result. Read both revisions for actions based on an assignment.
        val failed = copy(stale = true, issue = reason)
        val reconciled = if (selected != null && reason == ActivityIssue.Conflict) repository.reload(failed, false) else failed
        val latest = repository.loadBriefing(reconciled)
        if (latest.briefing == null) return latest
        val message = reason.recoveryNotice(action) ?: return latest
        return latest.copy(issue = null, notice = message)
    }

    private fun ActivityIssue.recoveryNotice(action: BriefingAction): String? {
        val reason = this
        return when {
            reason == ActivityIssue.Conflict -> "Activity changed. Review the latest updates before trying again."
            reason == ActivityIssue.Rejected && action is BriefingAction.Propose ->
                "Check your steps and dependencies. A new permission level requires a new draft."
            reason == ActivityIssue.Offline || reason == ActivityIssue.Busy ->
                "The result was uncertain. Check the refreshed briefing and Activity before trying again."
            else -> null
        }
    }

    private suspend fun ActivityState.applied(
        action: BriefingAction,
        next: ActivityBriefing,
    ): ActivityState {
        val updated = copy(briefing = next)
        return when (action) {
            is BriefingAction.Plan -> updated.copy(panel = PlanningPanel.Plan, editor = next.plan.editor())
            is BriefingAction.Propose -> updated.openProposal(next.proposalId)
            is BriefingAction.Discard -> updated.copy(editor = PlanEditor(), notice = "Draft discarded.")
            is BriefingAction.Objective ->
                updated.copy(
                    panel = PlanningPanel.Objectives,
                    editor = PlanEditor(),
                    notice = "Objective added.",
                )
            is BriefingAction.RoutineChange -> updated.routineChanged(action)
            else -> updated.afterPreferenceChange(action)
        }
    }

    private fun ActivityState.routineChanged(action: BriefingAction.RoutineChange) =
        when (action) {
            is BriefingAction.EditRoutine -> copy(panel = PlanningPanel.Routines, editor = PlanEditor(), notice = "Version saved.")
            is BriefingAction.SaveRoutine -> copy(notice = "Routine saved. Each use needs a new review.")
            is BriefingAction.RestoreRoutine -> copy(notice = "Version restored.")
            is BriefingAction.DeleteRoutine -> copy(notice = "Routine deleted.")
        }

    private suspend fun ActivityState.openProposal(id: String?): ActivityState {
        if (id == null) return copy(stale = true, issue = ActivityIssue.Unsupported)
        val selected = copy(selected = id, assignment = null, panel = null, editor = PlanEditor(), briefing = null)
        return try {
            selected.display(repository.assignment(id)).copy(notice = "Proposal ready for review. No work has started.")
        } catch (failure: ActivityFailure) {
            // The POST succeeded. Retry only the GET, including after process recreation.
            selected.copy(stale = true, issue = failure.issue, notice = "Proposal created. Refresh to open it.")
        }
    }
}
