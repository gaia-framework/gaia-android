package com.gaiaframework.gaia.feature.insights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.InsightDiscussion
import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.features.insightAccessChanged
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightFeedback
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject

@HiltViewModel
class InsightsViewModel
    @Inject
    constructor(
        private val repository: InsightRepository,
        events: UserEventRepository,
        private val registration: PushRegistrationCoordinator,
        val discussion: InsightDiscussion,
    ) : ViewModel() {
        val pushState = registration.state
        private val mutable = MutableStateFlow(InsightsUiState())
        val state = mutable.asStateFlow()
        val changes =
            merge(
                events.events.filter { it.family == "notification" || it.family == "insight" }.map { it.insightAccessChanged },
                events.connected
                    .drop(1)
                    .filter { it }
                    .map { false },
            )
        private var refreshPending = false
        private var work: Job? = null
        private var generation = 0L
        private var initialized = false
        private var current: InsightsUiState
            get() = mutable.value
            set(value) {
                mutable.value = value
            }

        fun resume(destination: InsightDestination) {
            val id = if (initialized) current.detail?.id else destination.id
            val scope = if (initialized) current.scope else destination.scope
            val settings = if (initialized) current.settingsOpen else destination.settings
            initialized = true
            refreshPending = false
            work?.cancel()
            current =
                InsightsUiState(
                    scope = scope,
                    feed = current.feed,
                    settingsOpen = settings,
                    reviewPage = current.reviewPage,
                    planningForm = current.planningForm,
                )
            perform { load(id, markRead = id != null && current.reviewPage == null) }
        }

        fun refreshVisible(accessChanged: Boolean = false) {
            if (accessChanged) {
                current = current.copy(detail = null, planningForm = null, planningReview = null)
                resume(InsightDestination())
                return
            }
            if (current.busy) refreshPending = true else perform { load(current.detail?.id) }
        }

        fun onAction(action: InsightsAction) {
            if (current.busy) {
                current = current.whilePlanning(action)
                return
            }
            when (action) {
                InsightsAction.Back -> {
                    when {
                        current.settings == null -> {
                            current = InsightsUiState(scope = current.scope, feed = current.feed)
                            perform { load() }
                        }
                        current.leavingReview -> select(current.scope, current.feed)
                        else -> current = current.closeTopLayer()
                    }
                }
                is InsightsAction.ShowReview -> {
                    if (current.canShow(action.page)) {
                        current = current.copy(reviewPage = action.page, detail = null, items = emptyList(), next = null)
                        perform { load() }
                    }
                }
                else -> route(action)
            }
        }

        private fun route(action: InsightsAction) {
            when (action) {
                is InsightsAction.Plan -> current = current.editPlanning(action.form)
                InsightsAction.Settings, InsightsAction.ReviewDelivery -> {
                    current =
                        current.copy(
                            settingsOpen = true,
                            reviewDelivery = action == InsightsAction.ReviewDelivery,
                            detail = null,
                            notice = null,
                        )
                    perform { load() }
                }
                is InsightsAction.SelectFeed -> select(current.scope, action.feed)
                is InsightsAction.SelectScope -> select(action.scope, current.feed)
                InsightsAction.Reload -> perform { load(current.detail?.id) }
                InsightsAction.More -> perform { page(current.next) }
                is InsightsAction.Open -> perform { open(action.id) }
                else -> perform { change(action) }
            }
        }

        private fun select(
            scope: InsightScope,
            feed: InsightFeed,
        ) {
            current = InsightsUiState(scope = scope, feed = feed, settings = current.settings)
            perform { page() }
        }

        private suspend fun change(action: InsightsAction) {
            when (action) {
                is InsightsAction.Save -> save(action.preferences)
                InsightsAction.CheckNow -> {
                    val count = repository.refresh(current.scope)
                    current = current.copy(notice = "Queued $count checks. Updates appear here automatically.")
                }
                is InsightsAction.Respond -> respond(action)
                is InsightsAction.ChangeDelivery -> current = repository.changeDelivery(current, action)
                is InsightsAction.Preview -> current = repository.withPreview(current, action)
                is InsightsAction.Confirm -> confirm(action.previewId)
                InsightsAction.ClearHistory -> {
                    val count = repository.clearHistory()
                    current = current.copy(notice = "History cleared ($count).")
                    load()
                }
                else -> review(action)
            }
        }

        private suspend fun review(action: InsightsAction) {
            if (action is InsightsAction.Evaluate) {
                val form = action.form
                val query = current.planningQuery(form) ?: return
                val answer = repository.reviewPlan(form, query)
                current = current.withAnswer(form, answer)
                return
            }
            if (current.reviewPage != null && !current.settingsOpen) {
                current = repository.updateVisit(current, action)
                if (action.changesZone) load()
                return
            }
            if (!current.settingsOpen) return
            current = repository.reviewSettings(current, action)
            if (action is InsightsAction.ImportHistory) load()
        }

        private suspend fun load(
            id: String? = null,
            markRead: Boolean = false,
        ) {
            val status = repository.status()
            val settings = repository.settings(status, destinationsOnly = !current.settingsOpen)
            val previousPage = current.reviewPage
            current = current.reconcile(settings)
            if (current.reviewPage == InsightReviewPage.Quiet) {
                current = current.copy(report = repository.quiet(current.scope, current.simulation))
                return
            }
            if (!current.collecting) return
            val item = id?.takeIf { previousPage == current.reviewPage }?.let { readDetail(it, markRead) }
            val wasRevised = current.detail?.revision != item?.revision
            current = current.copy(detail = item, preview = current.preview.takeUnless { wasRevised })
            if (current.items.size > 1) {
                reloadPages()
            } else {
                page()
            }
        }

        private suspend fun reloadPages() {
            val target = current.items.size
            page()
            while (current.next != null && current.items.size < target) {
                val previous = current.items.size
                page(current.next)
                if (current.items.size <= previous) break
            }
        }

        private suspend fun page(after: String? = null) {
            if (!current.collecting) return
            if (current.reviewPage != null) {
                current = repository.refreshReview(current)
                return
            }
            val page = repository.list(current.scope, current.feed, after)
            val kept = if (after == null) emptyList() else current.items
            val valid = page.items.filter { it.inScope(current.scope) }
            val groups = if (after == null) repository.briefingGroups(current) else current.briefingGroups
            current = current.copy(items = (kept + valid).distinctBy { it.id }, next = page.nextCursor, briefingGroups = groups)
        }

        private suspend fun readDetail(
            id: String,
            markRead: Boolean,
        ): Insight {
            val item = repository.detail(id)
            if (!item.inScope(current.scope)) {
                if (!markRead || !current.canOpenProjectAlert(item)) throw InsightFailure(InsightIssue.Unavailable)
                current = current.copy(scope = InsightScope(projectId = item.projectId))
            }
            if (!markRead || item.read || item.state != "active") return item
            // Feedback acknowledges the change but can omit server-resolved actions and receipts.
            repository.feedback(item, InsightFeedback.Read)
            val refreshed = repository.detail(id)
            if (!refreshed.inScope(InsightScope(item.projectId, item.assistantId))) throw InsightFailure(InsightIssue.Unavailable)
            return refreshed
        }

        private suspend fun open(id: String) {
            val detail = readDetail(id, markRead = current.reviewPage == null)
            current = current.copy(detail = detail, items = current.items.map { if (it.id == id) detail else it })
        }

        private suspend fun save(next: InsightPreferences) {
            val settings = current.settings ?: return
            if (next.revision != settings.preferences.revision) throw InsightFailure(InsightIssue.Conflict)
            val result = repository.update(settings.preferences, next.withAllowedPriorities())
            if (settings.preferences.push != result.push) {
                viewModelScope.launch { runCatching { registration.sync() } }
            }
            current =
                current.reconcile(settings.copy(preferences = result)).copy(
                    notice = "Settings saved.",
                    items = emptyList(),
                    next = null,
                )
            // The available project and integration catalog depends on the new consent.
            load()
        }

        private suspend fun respond(action: InsightsAction.Respond) {
            val item = current.requireDetail(action.id, action.revision)
            val until = action.snoozeHours?.let { Instant.now().plus(it, ChronoUnit.HOURS).toString() }
            val result = repository.feedback(item, action.feedback, until)
            current = current.copy(detail = null, notice = "Updated · ${result.state.titleCase()}")
            load()
        }

        private suspend fun confirm(previewId: String) {
            val item = current.detail ?: return
            val preview = current.preview ?: return
            if (preview.id != previewId) throw InsightFailure(InsightIssue.Conflict)
            current = current.copy(preview = null)
            val latest = repository.detail(item.id)
            if (latest.revision != item.revision || preview.expiresAt.instant()?.isAfter(Instant.now()) != true) {
                throw InsightFailure(InsightIssue.Conflict)
            }
            val receipt = repository.execute(item, preview.id)
            current = current.copy(receipt = receipt)
            load()
        }

        private fun perform(block: suspend () -> Unit) {
            val request = ++generation
            current = current.copy(busy = true, error = null, notice = null, planningReview = null, planningError = null)
            work =
                viewModelScope.launch {
                    try {
                        block()
                    } catch (failure: InsightFailure) {
                        if (request == generation) recover(failure.issue)
                    } finally {
                        if (request == generation) {
                            current = current.copy(busy = false)
                            if (refreshPending) {
                                refreshPending = false
                                refreshVisible()
                            }
                        }
                    }
                }
        }

        private suspend fun recover(issue: InsightIssue) {
            current =
                InsightsUiState(
                    scope = current.scope,
                    settingsOpen = current.settingsOpen,
                    feed = current.feed,
                    reviewPage = current.reviewPage,
                    busy = true,
                )
            if (issue == InsightIssue.Conflict) {
                try {
                    load()
                } catch (secondary: InsightFailure) {
                    current = current.copy(error = secondary.issue.description())
                    return
                }
            }
            current = current.copy(error = current.recoveryMessage(issue))
        }
    }

private val InsightsUiState.leavingReview get() = !settingsOpen && detail == null && receipt == null && reviewPage != null

internal fun InsightsUiState.requireDetail(
    id: String,
    revision: Long,
): Insight =
    detail?.takeIf { it.id == id && it.revision == revision && it.inScope(scope) }
        ?: throw InsightFailure(InsightIssue.Conflict)

private suspend fun InsightRepository.withPreview(
    state: InsightsUiState,
    action: InsightsAction.Preview,
): InsightsUiState {
    val item = state.requireDetail(action.id, action.revision)
    if (action.action !in item.actions || state.settings?.status?.actionsEnabled != true) throw InsightFailure(InsightIssue.Conflict)
    return state.copy(preview = preview(item, action.action, action.reminder))
}

private fun InsightsUiState.reconcile(next: InsightSettings): InsightsUiState {
    val changed = settings?.preferences?.revision != next.preferences.revision
    val updated = copy(settings = next, simulation = simulation.takeUnless { changed })
    val page = reviewPage?.takeIf(updated::canShow)
    if (!updated.collecting || page != reviewPage) {
        return InsightsUiState(
            scope = scope,
            feed = feed,
            settingsOpen = settingsOpen,
            settings = next,
            busy = busy,
            notice = notice,
            reviewPage = page.takeIf { it == InsightReviewPage.Quiet },
            simulation = updated.simulation.takeIf { page == InsightReviewPage.Quiet },
        )
    }
    val discard = changed || !next.status.actionsEnabled
    return updated.copy(
        continuity = continuity.takeUnless { changed },
        briefingGroups = if (changed) emptyList() else briefingGroups,
        history = history.takeUnless { changed },
        diagnostics = diagnostics.takeUnless { changed },
        preview = preview.takeUnless { discard },
        receipt = receipt.takeUnless { discard },
    )
}
