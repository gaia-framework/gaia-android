package com.gaiaframework.gaia.feature.chats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.PendingSubagentOperation
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.AgentTeamAttempt
import com.gaiaframework.gaia.core.model.AgentTeamSummary
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentPage
import com.gaiaframework.gaia.core.model.normalizeSubagentName
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.UUID
import javax.inject.Inject

data class SubagentsUiState(
    val parents: List<Run> = emptyList(),
    val activeParent: Run? = null,
    val taskGroups: List<SubagentTaskGroup> = emptyList(),
    val parentRunId: String? = null,
    val focusedParentRunId: String? = null,
    val workers: List<Subagent> = emptyList(),
    val selectedId: String? = null,
    val runs: List<Run> = emptyList(),
    val selectedRunId: String? = null,
    val historySelection: Boolean = false,
    val conversationOverview: Boolean = true,
    val recovery: RunRecovery? = null,
    val messages: List<ConversationMessage> = emptyList(),
    val draft: String = "",
    val nameDraft: String = "",
    val loading: Boolean = true,
    val busy: Boolean = false,
    val actionRecoveryRequired: Boolean = false,
    val refreshedAtMillis: Long = 0,
    val error: String? = null,
    val unconfirmedInstruction: PendingSubagentOperation? = null,
)

data class SubagentTaskGroup(
    val parent: Run,
    val workers: List<Subagent>,
    val error: String? = null,
    val team: AgentTeamSummary? = null,
    val teamMode: Boolean = false,
)

@HiltViewModel
class SubagentsViewModel
    @Inject
    constructor(
        private val workers: SubagentRepository,
        private val runs: RunRepository,
        private val conversations: ConversationRepository,
        teams: AgentTeamRepository? = null,
        media: MediaRepository? = null,
    ) : ViewModel() {
        internal val board = teams?.let { AgentTeamController(viewModelScope, it) }
        private val mutableState = MutableStateFlow(SubagentsUiState())
        private val inspector = ChildRunInspector(workers, runs, conversations)
        val state = mutableState.asStateFlow()
        private val mutableInspectorOpen = MutableStateFlow(false)
        val inspectorOpen = mutableInspectorOpen.asStateFlow()
        private var observation: Job? = null
        private var conversationId: String? = null
        private var lastPreferredParentId: String? = null
        private var preferredChildRunId: String? = null
        private var inspectionVisible = true
        private var generation = 0L
        private var refreshSequence = 0L
        private var pendingMutation: PendingMutation? = null
        private var mutation: Job? = null
        private var authorizationObserved = false
        private var authorizationScope: String? = null

        // A successful recovery may briefly replay an already acknowledged decision.
        private val acknowledgedApprovals = mutableMapOf<Pair<String, String>, SubagentApprovalReceipt>()

        init {
            viewModelScope.launch {
                workers.authorizationScope.distinctUntilChanged().collect { scope ->
                    if (authorizationObserved && scope != authorizationScope) clearPrivateState()
                    authorizationObserved = true
                    authorizationScope = scope
                    if (scope == null) clearPrivateState()
                }
            }
        }

        fun clearPrivateState() {
            board?.clear()
            generation += 1
            refreshSequence += 1
            observation?.cancel()
            mutation?.cancel()
            conversationId = null
            lastPreferredParentId = null
            preferredChildRunId = null
            pendingMutation = null
            acknowledgedApprovals.clear()
            mutableState.value = SubagentsUiState()
            mutableInspectorOpen.value = false
        }

        fun observe(
            conversationId: String,
            preferredRunId: String?,
            inspect: Boolean = true,
        ) {
            if (authorizationObserved && authorizationScope == null) return
            inspectionVisible = inspect
            if (this.conversationId != conversationId || mutableState.value.preferredParentChanged(preferredRunId, lastPreferredParentId)) {
                if (this.conversationId != conversationId) {
                    acknowledgedApprovals.clear()
                    board?.clear()
                }
                if (this.conversationId != null) mutableInspectorOpen.value = false
                this.conversationId = conversationId
                lastPreferredParentId = preferredRunId
                generation += 1
                pendingMutation = null
                preferredChildRunId = null
                mutableState.value = SubagentsUiState(parentRunId = preferredRunId)
            }
            if (preferredRunId != null) lastPreferredParentId = preferredRunId
            restartObservation()
        }

        fun setInspectorOpen(
            open: Boolean,
            conversationOverview: Boolean? = null,
            focusedParentRunId: String? = null,
        ) {
            if (open && conversationOverview == true) {
                if (mutableState.value.busy) return
                if (focusedParentRunId != null) selectParent(focusedParentRunId)
                mutableState.update { it.copy(focusedParentRunId = focusedParentRunId) }
                selectWorker(null)
            }
            conversationOverview?.let { overview -> mutableState.update { it.copy(conversationOverview = overview) } }
            mutableInspectorOpen.value = open
            if (inspectionVisible == open) return
            inspectionVisible = open
            refreshSequence += 1
            restartObservation()
        }

        fun stopObserving() {
            observation?.cancel()
            observation = null
        }

        fun selectParent(id: String) {
            if (mutableState.value.busy || mutableState.value.parentRunId == id) return
            generation += 1
            preferredChildRunId = null
            mutableState.value = mutableState.value.selectingParent(id)
            restartObservation()
        }

        fun selectWorker(id: String?) {
            if (mutableState.value.busy) return
            generation += 1
            preferredChildRunId = null
            mutableState.update {
                it.copy(
                    historySelection = it.hasFocusedAssignment(id),
                    activeParent = null,
                    selectedId = id,
                    runs = emptyList(),
                    selectedRunId = null,
                    recovery = null,
                    messages = emptyList(),
                    loading = true,
                )
            }
            restartObservation()
        }

        fun selectRun(id: String?) {
            if (mutableState.value.busy) return
            generation += 1
            preferredChildRunId = id
            mutableState.update { it.copy(focusedParentRunId = null) }
            mutableState.update { it.copy(historySelection = id != null, selectedRunId = id, recovery = null) }
            restartObservation()
        }

        fun draftChanged(
            text: String = mutableState.value.draft,
            name: String = mutableState.value.nameDraft,
        ) {
            mutableState.update { it.copy(draft = text, nameDraft = name) }
        }

        fun submit() {
            val snapshot = mutableState.value
            val parentId = snapshot.activeDelegatedParentId ?: return
            val text = snapshot.draft.trim()
            if (!snapshot.canSendInstruction) return
            val identity = snapshot.selectedId ?: parentId
            val owner = generation
            val pending =
                pendingMutation.next(
                    identity,
                    text,
                    normalizeSubagentName(snapshot.nameDraft).takeIf {
                        snapshot.selectedId ==
                            null
                    },
                )
            pendingMutation = pending
            mutate {
                val selectedRunId =
                    if (snapshot.selectedId == null) {
                        val worker = workers.spawn(parentId, text, null, pending.key, normalizeSubagentName(snapshot.nameDraft))
                        if (owner == generation) {
                            mutableState.update {
                                it.withAcknowledgedSpawn(worker)
                            }
                        }
                        worker.latestRunId
                    } else {
                        workers
                            .followUpForParent(snapshot.selectedId, text, pending.key, checkNotNull(snapshot.activeDelegatedParentId))
                            .also { run ->
                                if (owner == generation) {
                                    mutableState.update {
                                        it.withAcknowledgedFollowUp(run)
                                    }
                                }
                            }.id
                    }
                if (owner == generation) {
                    pendingMutation = null
                    preferredChildRunId = null
                    mutableState.update {
                        it.copy(
                            draft = "",
                            nameDraft = "",
                            historySelection = false,
                            selectedRunId = selectedRunId,
                            recovery = null,
                        )
                    }
                }
            }
        }

        fun retryUnconfirmedInstruction() {
            val pending = workers.pendingOperation() ?: return
            val key = pending.idempotencyKey
            if (key.isNullOrBlank()) {
                mutableState.update { it.copy(error = "The original retry identity is unavailable. Refresh without resending.") }
                return
            }
            val owner = generation
            mutate {
                val result = workers.retryAdmission(pending, key)
                if (owner == generation) {
                    pendingMutation = null
                    mutableState.update { it.withRetriedAdmission(pending, result) }
                }
            }
        }

        fun stopRun() {
            val snapshot = mutableState.value
            if (snapshot.reviewingHistoricalAssignment) return
            val workerId = snapshot.selectedId ?: return
            val expectedRunId = snapshot.workers.firstOrNull { it.id == workerId && it.state == "open" }?.currentRunId ?: return
            val owner = generation
            mutate {
                if (workers.get(workerId).currentRunId != expectedRunId) {
                    refresh(owner)
                    throw StaleSubagentRunException()
                }
                requireObservationOwner(owner, generation)
                runs.cancel(expectedRunId)
                mutableState.requireActionRecovery(owner == generation)
            }
        }

        fun closeWorker() {
            val id = mutableState.value.selectedId ?: return
            if (mutableState.value.workers
                    .firstOrNull { it.id == id }
                    ?.state != "open"
            ) {
                return
            }
            val owner = generation
            mutate {
                val closed = workers.close(id)
                check(closed.id == id) { "Worker identity changed." }
                if (owner == generation) {
                    mutableState.update {
                        it.copy(
                            workers =
                                it.workers.map { worker ->
                                    if (worker.id ==
                                        id
                                    ) {
                                        closed.retainingKnownContext(worker)
                                    } else {
                                        worker
                                    }
                                },
                        )
                    }
                }
            }
        }

        fun decideApproval(approved: Boolean) {
            val snapshot = mutableState.value.recovery ?: return
            val approvalId = snapshot.pendingApproval?.approvalRequestId ?: return
            if (mutableState.value.currentApproval?.approvalRequestId != approvalId) return
            val owner = generation
            mutate {
                val current = runs.recovery(snapshot.run.id)
                requireObservationOwner(owner, generation)
                check(current.run.id == snapshot.run.id && current.run.conversationId == snapshot.run.conversationId)
                check(current.pendingApproval?.approvalRequestId == approvalId) { "This approval changed. Refresh before deciding." }
                val receipt = approvalReceipt(current, mutableState.value.messages, approved)
                if (approved) runs.approve(snapshot.run.id, approvalId) else runs.reject(snapshot.run.id, approvalId)
                if (owner == generation) {
                    acknowledgedApprovals[snapshot.run.id to approvalId] = receipt
                    if (acknowledgedApprovals.size > MAX_APPROVAL_RECEIPTS) acknowledgedApprovals.remove(acknowledgedApprovals.keys.first())
                    mutableState.update { it.withAcknowledgedApproval(acknowledgedApprovals.values) }
                }
            }
        }

        private fun mutate(action: suspend () -> Unit) {
            if (mutableState.value.busy || mutableState.value.actionRecoveryRequired) return
            val owner = generation
            refreshSequence += 1
            mutableState.update { it.copy(busy = true, error = null) }
            mutation =
                viewModelScope.launch {
                    try {
                        requireObservationOwner(owner, generation)
                        runCatching {
                            action()
                            refresh(owner)
                        }.onFailure { error ->
                            if (error is CancellationException) throw error
                            if (error.isDefinitiveAdmissionRejection()) pendingMutation = null
                            if (owner == generation) {
                                mutableState.update {
                                    it.copy(error = subagentOperationError(error), unconfirmedInstruction = workers.pendingOperation())
                                }
                            }
                        }
                    } finally {
                        if (owner == generation) mutableState.update { it.copy(busy = false) }
                    }
                }
        }

        private suspend fun refresh(owner: Long) {
            val conversation = conversationId ?: return
            val refreshId = ++refreshSequence
            runCatching {
                val snapshot = mutableState.value
                val choices = runs.parentChoices(conversation, snapshot.parentRunId)
                val parents = choices.parents
                val parentId = snapshot.parentRunId ?: parents.firstOrNull()?.id
                val groups = workers.readGroups(parents.filter { it.id == parentId || it.id in choices.delegated }, snapshot.taskGroups)
                check(groups.firstOrNull { it.parent.id == parentId }?.error == null) { "Selected task activity is unavailable" }
                val children =
                    groups
                        .firstOrNull { it.parent.id == parentId }
                        ?.workers
                        .orEmpty()
                        .retainingWorkerContext(snapshot.workers)
                val inspection =
                    inspector.inspect(
                        children.firstOrNull { it.id == snapshot.selectedId },
                        preferredChildRunId,
                        includeContent = inspectionVisible,
                        preferredParentRunId = snapshot.focusedParentRunId.takeIf { snapshot.historySelection },
                    )
                val recovery = inspection.recovery?.projectApprovalReceipts(acknowledgedApprovals.values)
                val activity = runs.readAcknowledgedActivities(groups, inspection, acknowledgedApprovals.values)
                val observedChildren = children.withDetail(inspection.worker).map { it.withRecoveredActivity(activity[it.id]) }
                val taskGroups = groups.withRecoveredActivities(parentId, observedChildren, activity)
                val activeParent = verifiedActiveParent(conversation, choices.instructionTarget(snapshot.selectedId, parentId))
                if (isCurrentObservation(owner, generation, refreshId, refreshSequence)) {
                    mutableState.update {
                        it.copy(
                            parents = parents,
                            activeParent = activeParent,
                            taskGroups = taskGroups,
                            parentRunId = parentId,
                            workers = observedChildren,
                            runs = inspection.runs,
                            selectedRunId = inspection.runId,
                            recovery = recovery,
                            messages = inspection.messages.withApprovalProjection(inspection.recovery, acknowledgedApprovals.values),
                            loading = false,
                            actionRecoveryRequired = false,
                            refreshedAtMillis = System.currentTimeMillis(),
                            error = if (pendingMutation != null) it.error else taskGroups.firstNotNullOfOrNull { group -> group.error },
                            unconfirmedInstruction = workers.pendingOperation(),
                        )
                    }
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                if (isCurrentObservation(owner, generation, refreshId, refreshSequence)) {
                    mutableState.update {
                        it.copy(activeParent = null, loading = false, error = "Child tasks are unavailable. Reconnecting…")
                    }
                }
            }
        }

        internal val teamLibrary: TeamLibrary? =
            media?.let { repository ->
                TeamLibrary { query, cursor ->
                    val owner = generation
                    val page = repository.mediaPage(query = query, cursor = cursor)
                    check(owner == generation)
                    page
                }
            }

        internal val teamEvidence: suspend (AgentTeamAttempt) -> List<TeamEvidence> = { attempt ->
            val snapshot = state.value
            val owner = generation
            val worker = snapshot.workers.single { it.id == attempt.subagentId }
            val child = runs.run(attempt.childRunId)
            require(child.parentRunId == snapshot.parentRunId && child.id == attempt.childRunId)
            require(child.subagentId == worker.id && child.conversationId == worker.conversationId)
            val messages = conversations.messages(worker.conversationId)
            check(owner == generation)
            messages.evidenceFor(child)
        }

        private suspend fun verifiedActiveParent(
            conversation: String,
            candidate: Run?,
        ): Run? {
            if (candidate == null || !conversations.effectiveDelegationEnabled(conversation)) return null
            val canonical = runs.run(candidate.id)
            check(canonical.id == candidate.id && canonical.conversationId == conversation && canonical.subagentId == null) {
                "Active parent task ownership changed."
            }
            return canonical.takeIf { it.isOpenParent() }
        }

        private fun restartObservation() {
            observation?.cancel()
            val owner = generation
            observation =
                viewModelScope.launch {
                    while (true) {
                        if (!mutableState.value.busy) refresh(owner)
                        val snapshot = mutableState.value
                        val active =
                            snapshot.parents.any { it.isOpenParent() } ||
                                snapshot.taskGroups.any { group -> group.workers.any { it.currentRunId != null } }
                        delay(if (active) ACTIVE_REFRESH_MILLIS else IDLE_REFRESH_MILLIS)
                    }
                }
        }

        private companion object {
            const val MAX_APPROVAL_RECEIPTS = 512
            const val ACTIVE_REFRESH_MILLIS = 3_000L
            const val IDLE_REFRESH_MILLIS = 15_000L
        }
    }

private class StaleSubagentRunException : RuntimeException()

private fun Throwable.isDefinitiveAdmissionRejection(): Boolean =
    this is GaiaServiceException &&
        (
            (statusCode == 409 && errorCode in setOf("parent_run_closed", "subagent_parent_closed")) ||
                (statusCode in 400..499 && statusCode !in setOf(408, 409, 429) && retryable != true)
        )

private fun List<Subagent>.withDetail(detail: Subagent?) =
    map { child -> detail?.takeIf { it.id == child.id }?.retainingKnownContext(child) ?: child }

private fun List<Subagent>.retainingWorkerContext(prior: List<Subagent>) =
    map { child ->
        prior.fold(child) { observed, known -> observed.retainingKnownContext(known) }
    }

private data class ParentChoices(
    val parents: List<Run>,
    val delegated: Set<String>,
    val current: Run?,
)

private fun ParentChoices.instructionTarget(
    selectedWorker: String?,
    selectedParent: String?,
): Run? {
    if (selectedWorker != null) return current
    return parents.firstOrNull { it.id == selectedParent && it.isOpenParent() } ?: current
}

private suspend fun RunRepository.parentChoices(
    conversation: String,
    requested: String?,
): ParentChoices {
    val delegated = subagentParents(conversation)
    check(delegated.all { it.conversationId == conversation && it.subagentId == null }) { "Parent task ownership changed." }
    val current =
        list(conversation).firstOrNull { it.conversationId == conversation && it.subagentId == null && it.isOpenParent() }
    val listed = (listOfNotNull(current) + delegated).distinctBy(Run::id)
    if (requested == null || listed.any { it.id == requested }) return ParentChoices(listed, delegated.map { it.id }.toSet(), current)
    val missing = run(requested)
    check(missing.id == requested && missing.conversationId == conversation && missing.subagentId == null) {
        "Parent task ownership changed."
    }
    return ParentChoices(listOf(missing) + listed, delegated.map { it.id }.toSet(), current)
}

private fun Run.isOpenParent() =
    status in setOf(RunStatus.QUEUED, RunStatus.RUNNING, RunStatus.WAITING_FOR_APPROVAL, RunStatus.WAITING_FOR_SUBAGENTS)

private fun subagentOperationError(error: Throwable): String =
    if (error is StaleSubagentRunException) {
        "The worker's current turn changed. Review the updated activity before stopping."
    } else {
        when ((error as? GaiaServiceException)?.errorCode) {
            "delegation_disabled" -> "Delegation is disabled for this parent Run. Enable it before starting a new parent Run."
            "parent_run_closed", "subagent_parent_closed" -> "This parent Run has finished and cannot accept more work."
            "subagent_closed" -> "This worker is closed. Its history remains available."
            "subagent_total_limit" -> "This parent Run has reached its child task limit."
            "subagent_idempotency_conflict" -> "This retry differs from the accepted request. Refresh before sending again."
            else -> "The operation could not complete. Reconnect and retry the same request."
        }
    }

private data class PendingMutation(
    val identity: String,
    val text: String,
    val key: String,
    val name: String?,
)

private fun PendingMutation?.next(
    identity: String,
    text: String,
    name: String?,
): PendingMutation =
    this?.takeIf { it.identity == identity && it.text == text && it.name == name }
        ?: PendingMutation(identity, text, UUID.randomUUID().toString(), name)

private fun requireObservationOwner(
    owner: Long,
    generation: Long,
) {
    if (owner != generation) throw CancellationException("Child review authorization changed")
}

private fun isCurrentObservation(
    owner: Long,
    generation: Long,
    refresh: Long,
    sequence: Long,
) = owner == generation && refresh == sequence

private suspend fun SubagentRepository.allWorkers(parentId: String): SubagentPage {
    var first: SubagentPage? = null
    val children =
        buildList {
            var cursor: String? = null
            val seen = mutableSetOf<String>()
            do {
                val page = list(parentId, cursor)
                if (first == null) first = page
                addAll(page.items)
                cursor = page.nextCursor
                check(cursor == null || seen.add(cursor)) { "Repeated child task cursor" }
            } while (cursor != null)
        }

    return checkNotNull(first).copy(items = children, nextCursor = null)
}

private suspend fun SubagentRepository.readGroups(
    parents: List<Run>,
    priorGroups: List<SubagentTaskGroup>,
): List<SubagentTaskGroup> =
    coroutineScope {
        val gate = Semaphore(4)
        parents
            .map { parent ->
                async {
                    readGroup(parent, priorGroups.firstOrNull { it.parent.id == parent.id }, priorGroups.flatMap { it.workers }, gate)
                }
            }.awaitAll()
    }

private fun SubagentTaskGroup.settledFor(parent: Run) =
    error == null && !parent.isOpenParent() && workers.isNotEmpty() && workers.all { it.state == "closed" }

private suspend fun SubagentRepository.readGroup(
    parent: Run,
    prior: SubagentTaskGroup?,
    knownWorkers: List<Subagent>,
    gate: Semaphore,
): SubagentTaskGroup {
    if (prior?.settledFor(parent) == true) return prior.copy(parent = parent)
    val retained = prior?.workers.orEmpty()
    val page =
        runCatching {
            gate.withPermit { allWorkers(parent.id) }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            // Preserve the known delegation mode while reconnecting. Standard subagent
            // instructions must never become available just because a team read failed.
            return (prior ?: SubagentTaskGroup(parent, retained)).copy(
                parent = parent,
                error = "Some task activity is unavailable. Reconnecting…",
            )
        }
    val children = page.items.retainingWorkerContext(retained + knownWorkers)
    check(
        children.all {
            it.parentConversationId?.let { owner -> owner == parent.conversationId } ?: (it.parentRunId == parent.id)
        },
    ) { "Worker task ownership changed" }
    return SubagentTaskGroup(parent, children, team = page.team, teamMode = page.teamMode || page.team != null)
}

/** Recheck acknowledged waiting overviews, since a different request can later use the same Run. */
private suspend fun RunRepository.readAcknowledgedActivities(
    groups: List<SubagentTaskGroup>,
    inspection: ChildRunSnapshot,
    receipts: Collection<SubagentApprovalReceipt>,
): Map<String, RunRecovery?> =
    coroutineScope {
        val gate = Semaphore(4)
        val acknowledgedRuns = receipts.map { it.runId }.toSet()
        val observed =
            inspection.worker
                ?.takeIf { inspection.recovery?.run?.id == (it.currentRunId ?: it.latestRunId) }
                ?.let { worker -> inspection.recovery?.let { worker.id to it.projectApprovalReceipts(receipts) } }
        val candidates =
            groups
                .flatMap { it.workers }
                .distinctBy { it.id }
                .filter { it.id != observed?.first && it.needsApprovalReview && it.currentRunId in acknowledgedRuns }
        candidates
            .map { worker ->
                async {
                    val recovery =
                        runCatching {
                            gate
                                .withPermit { recovery(checkNotNull(worker.currentRunId)) }
                                .also {
                                    check(it.run.id == worker.currentRunId && it.run.conversationId == worker.conversationId)
                                }.projectApprovalReceipts(receipts)
                        }.getOrElse { error ->
                            if (error is CancellationException) throw error
                            null
                        }
                    worker.id to recovery
                }
            }.awaitAll()
            .toMap() + listOfNotNull(observed).toMap()
    }
