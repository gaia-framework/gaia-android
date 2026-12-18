package com.gaiaframework.gaia.feature.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityIssue
import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.model.activity.ActivitySection
import com.gaiaframework.gaia.core.model.activity.AssignmentCommand
import com.gaiaframework.gaia.core.model.insights.InsightScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class ActivityViewModel
    @Inject
    constructor(
        private val repository: ActivityRepository,
        private val destinations: ActivityDestinations,
        events: UserEventRepository,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(ActivityState())
        internal val state = mutable.asStateFlow()
        internal val planner = ActivityPlanner(repository, mutable, ::request)
        internal val context = ActivityContext(repository, viewModelScope, mutable, ::begin)
        internal val appointments = AppointmentPicker(repository, viewModelScope, state, ::edit)
        private var input: ActivityInput? = null
        internal val updates = events.activityUpdates()
        internal var initialized = false
            private set
        private var pendingRefresh = false
        private var choices: Job? = null

        internal fun resume(
            selected: String?,
            section: ActivitySection,
            initial: ActivityInput? = null,
        ) {
            if (!initialized) {
                initialized = true
                input = initial
                mutable.value = ActivityState(selected = selected, section = section)
                loadChoices()
            }
            refresh()
        }

        internal fun refresh(more: Boolean = false) {
            val current = mutable.value
            if (current.busy) {
                pendingRefresh = true
            } else if (current.canRefresh) {
                request(reloading = true) {
                    val next = repository.reload(it, more)
                    if (more || next.draft != null || next.review != null) next else repository.loadBriefing(next)
                }
            }
        }

        internal fun browse(
            section: ActivitySection,
            filter: InsightScope? = state.value.filter,
        ) {
            val current = state.value
            if (current.busy) return
            mutable.value = ActivityState(section, filter, destinations = current.destinations, capabilities = current.capabilities)
            refresh()
        }

        internal fun open(id: String) {
            val current = state.value
            if (current.busy) return
            mutable.value = current.copy(selected = id, assignment = null, stale = true, notice = null, panel = null, briefing = null)
            refresh()
        }

        internal fun back() {
            val current = mutable.value
            if (current.busy) return
            when {
                current.panel != null -> planner.close()
                current.handoff != null -> mutable.value = current.copy(handoff = null)
                current.review != null -> mutable.value = current.copy(review = null)
                current.selected != null && current.draft != null ->
                    mutable.value = current.copy(selected = null, assignment = null, issue = null, notice = null, stale = false)
                else -> browse(current.section)
            }
        }

        internal fun begin(draft: Draft) {
            val current = state.value
            if (current.busy || !current.canDelegate) return
            mutable.value = current.copy(assignment = null, review = null, selected = null, shared = null)
            edit(draft)
        }

        internal fun edit(draft: Draft) {
            val current = state.value
            if (current.busy || !current.canDelegate) return
            mutable.value = current.copy(draft = draft, issue = null, notice = null)
            if (current.draft?.scope != draft.scope) loadChoices(draft.scope)
        }

        private fun loadChoices(scope: InsightScope? = null) {
            choices?.cancel()
            mutable.update { it.copy(destinations = it.destinations.copy(goals = emptyList(), loading = true)) }
            choices =
                viewModelScope.launch {
                    val result = destinations.load(scope)
                    mutable.update { it.copy(destinations = result) }
                }
        }

        internal fun controls(update: ActivityControlChange) {
            val current = state.value
            val policy = current.capabilities ?: return
            if (!current.canAct || update.revision != policy.policyRevision) return
            request {
                val result = update.apply(repository, policy)
                if (!result.context) context.clear()
                it.copy(capabilities = result, review = null, notice = "Activity controls saved.")
            }
        }

        internal fun propose() {
            val current = state.value
            val draft = current.draft ?: return
            val limits = current.capabilities ?: return
            if (draft.permission !in limits.permissions || draft.validation(limits.maxSteps) != null || draft.objective.isBlank()) return
            request { it.display(repository.propose(draft.toDraft(Instant.now()))) }
        }

        internal fun review(command: AssignmentCommand?) {
            val current = state.value
            val snapshot = current.assignment ?: return
            if (!current.canAct) return
            val allowed = if (command == null) snapshot.canStart else command in snapshot.actions
            if (!allowed || !current.permits(command)) return
            val requestId = UUID.randomUUID().toString()
            if (command?.feedbackLabel != null) {
                request { it.display(repository.command(snapshot, command, requestId)).copy(notice = "Feedback saved.") }
                return
            }
            mutable.value = current.copy(review = Review(snapshot, command, requestId))
            // Validate the snapshot again before enabling the confirmation.
            refresh()
        }

        internal fun decide(decision: Review) {
            val current = state.value
            if (!current.canAct || decision != current.review || decision.snapshot != current.assignment) return
            if (!current.permits(decision.command)) return
            request { previous ->
                val changed =
                    when (val command = decision.command) {
                        null -> repository.start(decision.snapshot, decision.requestId)
                        else -> repository.command(decision.snapshot, command, decision.requestId)
                    }
                val next = previous.display(changed)
                if (changed.canReplan) repository.loadBriefing(next) else next
            }
        }

        internal fun handoff() {
            val current = state.value
            val selected = current.selected ?: return
            if (!current.canAct || current.capabilities?.context != true) return
            request { it.copy(handoff = repository.handoff(selected)) }
        }

        internal fun claim(code: String) {
            if (state.value.capabilities?.context != true || code.isBlank()) return
            request { it.display(repository.claim(code.trim())) }
        }

        internal fun revoke() {
            val code = state.value.handoff?.code ?: return
            request {
                val notice = if (repository.revoke(code)) "Code revoked." else "Code is no longer active."
                it.copy(handoff = null, notice = notice)
            }
        }

        private fun openInput() {
            val source = input ?: return
            if (!state.value.canAct || !state.value.canDelegate) return
            input = null
            begin(Draft(source.scope, source.objective, source.steps.joinToString("\n"), goalId = source.goalId))
            mutable.update { it.copy(shared = source.sharedUrl) }
        }

        private fun request(
            reloading: Boolean = false,
            block: suspend (ActivityState) -> ActivityState,
        ) {
            val snapshot = state.value.copy(advice = null)
            if (snapshot.busy) return
            mutable.value = snapshot.copy(busy = true, refreshing = reloading, issue = null, notice = null)
            viewModelScope.launch {
                val next =
                    try {
                        block(snapshot.copy(issue = null, notice = snapshot.notice.takeIf { snapshot.issue == ActivityIssue.Conflict }))
                    } catch (failure: ActivityFailure) {
                        snapshot.failed(failure.issue)
                    }
                mutable.update { current ->
                    next.preserveEdits(snapshot, current).copy(destinations = current.destinations, shared = current.shared, busy = false)
                }
                openInput()
                if (pendingRefresh || (!reloading && next.issue == ActivityIssue.Conflict)) {
                    pendingRefresh = false
                    refresh()
                }
            }
        }
    }

private fun ActivityState.failed(reason: ActivityIssue): ActivityState {
    val revoked = reason == ActivityIssue.Unavailable
    val uncertain = reason == ActivityIssue.Offline || reason == ActivityIssue.Busy
    return copy(
        issue = reason,
        notice =
            when {
                uncertain && review != null -> "The result is unknown. Refresh before deciding again."
                reason == ActivityIssue.Conflict && review != null -> "This plan changed. Review the latest version before deciding."
                else -> null
            },
        review = review.takeIf { uncertain },
        assignment = assignment.takeUnless { revoked },
        handoff = handoff.takeUnless { revoked },
        page = page.takeUnless { revoked },
        briefing = briefing.takeUnless { revoked },
        panel = panel.takeUnless { revoked },
        editor = if (revoked) PlanEditor() else editor,
        stale = true,
    )
}
