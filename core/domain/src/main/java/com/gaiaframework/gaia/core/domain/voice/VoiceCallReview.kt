package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.PageRequest
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.domain.chat.preview
import com.gaiaframework.gaia.core.domain.chat.transcript
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.domain.features.VerifiedDeskSchedules
import com.gaiaframework.gaia.core.domain.features.hasVerifiedSchedules
import com.gaiaframework.gaia.core.model.ConversationSource
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.SourcePreview
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.approvalPreviewErrors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class VoiceReviewState(
    val tasks: List<RunRecovery> = emptyList(),
    val subagents: Map<String, VoiceSubagentActivity> = emptyMap(),
    val submitting: Set<String> = emptySet(),
    val unconfirmedDecisions: Set<String> = emptySet(),
    val unconfirmedAnswers: Set<String> = emptySet(),
    val answerDrafts: Map<String, String> = emptyMap(),
    val playbackUrl: String? = null,
    val playbackRevision: Long = 0,
    val playbackActive: Boolean = false,
    val exporting: Boolean = false,
    val openingArtifact: Boolean = false,
    val artifact: MediaExport? = null,
    val error: String? = null,
    val preview: SourcePreview? = null,
)

sealed interface VoiceReviewAction {
    data class Preview(
        val runId: String? = null,
        val source: ConversationSource? = null,
    ) : VoiceReviewAction

    sealed interface Transfer : VoiceReviewAction

    data class OpenArtifact(
        val runId: String,
        val mediaId: String,
    ) : Transfer

    data object ArtifactOpened : Transfer

    sealed interface Decision : VoiceReviewAction {
        val runId: String
        val reviewed: PendingRunApproval
    }

    data class Approve(
        override val runId: String,
        override val reviewed: PendingRunApproval,
        val schedules: VerifiedDeskSchedules? = null,
    ) : Decision

    data class Reject(
        override val runId: String,
        override val reviewed: PendingRunApproval,
    ) : Decision

    data class Answer(
        val runId: String,
        val text: String,
    ) : VoiceReviewAction

    data class AnswerDraft(
        val runId: String,
        val text: String,
    ) : VoiceReviewAction

    data class Cancel(
        val runId: String,
    ) : VoiceReviewAction

    data class Replay(
        val mediaId: String,
    ) : VoiceReviewAction

    data object StopReplay : VoiceReviewAction

    data class ReplayMany(
        val mediaIds: List<String>,
    ) : VoiceReviewAction

    sealed interface PlaybackOutcome : VoiceReviewAction {
        val revision: Long
        val errorMessage: String?
    }

    data class PlaybackEnded(
        override val revision: Long,
    ) : PlaybackOutcome {
        override val errorMessage: String? = null
    }

    data class PlaybackFailed(
        override val revision: Long,
    ) : PlaybackOutcome {
        override val errorMessage = "Audio playback is temporarily unavailable. Tap Play to retry."
    }

    data class Export(
        val sessionId: String,
        val kind: String,
        val destination: String,
    ) : Transfer

    data object CancelExport : Transfer
}

/** View-lifetime, in-memory read model. Ending audio never cancels accepted work. */
class VoiceCallReview(
    private val runs: RunRepository,
    private val media: MediaRepository,
    private val conversations: ConversationRepository,
    private val decisions: VoiceApprovalDecisionStore,
    voices: VoiceRepository? = null,
    subagents: SubagentRepository? = null,
) {
    private val mutableState = MutableStateFlow(VoiceReviewState())
    val state = mutableState.asStateFlow()
    private var identity: String? = null
    private var conversationId: String? = null
    private var playbackRequest = 0L
    private var allowedMedia = emptySet<String>()
    private var playlist = mutableListOf<String>()
    private val hydratedResults = mutableMapOf<String, String>()
    private val clarifications = VoiceClarificationReview(runs, decisions, mutableState) { identity }
    private val transfers = VoiceReviewTransfers(media, voices, mutableState, { identity }, ::reportFailure)
    private val children = subagents?.let { VoiceSubagentReview(it, mutableState) { identity } }
    val supportsSubagents: Boolean get() = children != null

    fun clear() = selectSession(null, null, emptyList())

    fun bind(
        scope: CoroutineScope,
        sessions: StateFlow<VoiceSessionState>,
    ) = scope.launch {
        sessions
            .map { ReviewBinding(it.sessionId, it.conversationId, it.taskRunIds, it.recordings.mapNotNull { item -> item.mediaId }) }
            .distinctUntilChanged()
            .collectLatest { selection ->
                val sessionId = selection.sessionId
                selectSession(sessionId, selection.conversationId, selection.mediaIds)

                if (sessionId != null && selection.conversationId != null) {
                    while (isActive && identity == sessionId) {
                        selection.runIds.forEach { id ->
                            if (needsRefresh(id)) refresh(id, sessionId)
                            state.value.taskInConversation(id, selection.conversationId)?.let { children?.refresh(it, sessionId) }
                        }
                        delay(2_000)
                    }
                }
            }
    }

    fun act(
        scope: CoroutineScope,
        action: VoiceReviewAction,
    ) {
        when (action) {
            is VoiceReviewAction.Preview -> mutableState.previewSource(scope, action, conversations) { identity }
            is VoiceReviewAction.Transfer -> transfers.act(scope, action)
            is VoiceReviewAction.AnswerDraft ->
                mutableState.update {
                    it.copy(answerDrafts = it.answerDrafts + (action.runId to action.text.take(8000)))
                }
            VoiceReviewAction.StopReplay -> stopPlayback()
            is VoiceReviewAction.Replay -> replay(scope, listOf(action.mediaId))
            is VoiceReviewAction.ReplayMany -> replay(scope, action.mediaIds)
            is VoiceReviewAction.PlaybackOutcome -> playbackOutcome(scope, action)
            else -> submit(scope, action)
        }
    }

    private val playbackOutcome: (CoroutineScope, VoiceReviewAction.PlaybackOutcome) -> Unit = { scope, action ->
        if (action.revision == playbackRequest) playNext(scope, action.errorMessage)
    }

    private fun selectSession(
        id: String?,
        conversation: String?,
        mediaIds: List<String>,
    ) {
        if (identity != id || conversationId != conversation) {
            identity = id
            conversationId = conversation
            playbackRequest++
            playlist.clear()
            hydratedResults.clear()
            transfers.cancel()
            mutableState.value = VoiceReviewState()
        }
        allowedMedia = mediaIds.toSet()
    }

    private fun needsRefresh(id: String): Boolean {
        val task = state.value.tasks.firstOrNull { it.run.id == id } ?: return true
        val resultPending = task.run.resultMessageId != null && hydratedResults[id] != task.run.resultMessageId

        return task.run.status !in TERMINAL || resultPending
    }

    private suspend fun refresh(
        id: String,
        expected: String,
    ) {
        runCatching {
            val recovery = runs.recovery(id)
            validate(recovery, id)
            val resultId = recovery.run.resultMessageId
            val result =
                if (resultId != null && recovery.run.status in TERMINAL) {
                    conversations
                        .transcript(recovery.run.conversationId, PageRequest(around = resultId, limit = 1))
                        .messages
                        .firstOrNull { it.id == resultId }
                        ?: error("Final task content has not arrived")
                } else {
                    null
                }

            reconcileDecision(recovery, expected)
            clarifications.reconcile(recovery, expected)
            publish(
                recovery.copy(
                    partialContent = result?.content ?: recovery.partialContent,
                    conversationSources = result?.conversationSources ?: recovery.conversationSources,
                    webSources =
                        result?.webSources ?: recovery.webSources,
                ),
                expected,
            )

            if (result != null && expected == identity) hydratedResults[id] = result.id
        }.onFailure { reportFailure(it, expected, "Task state could not be refreshed.") }
    }

    private fun publish(
        recovery: RunRecovery,
        expected: String,
    ) {
        if (expected != identity) return
        mutableState.update { current ->
            val prior = current.tasks.firstOrNull { it.run.id == recovery.run.id }

            if (!recovery.canReplace(prior)) {
                current
            } else {
                current.copy(
                    tasks =
                        if (prior == null) {
                            current.tasks + recovery
                        } else {
                            current.tasks.map {
                                if (it.run.id == recovery.run.id) recovery else it
                            }
                        },
                )
            }
        }
    }

    private fun stopPlayback(error: String? = null) {
        playbackRequest++
        playlist.clear()
        mutableState.update { it.copy(playbackUrl = null, playbackActive = false, error = error ?: it.error) }
    }

    private fun replay(
        scope: CoroutineScope,
        mediaIds: List<String>,
    ) {
        if (mediaIds.isEmpty() || mediaIds.size > 10_000 || mediaIds.any { it !in allowedMedia }) return
        stopPlayback()
        playlist = mediaIds.toMutableList()
        mutableState.update { it.copy(playbackActive = true, error = null) }
        playNext(scope)
    }

    private fun playNext(
        scope: CoroutineScope,
        error: String? = null,
    ) {
        val expected = identity ?: return

        if (error != null || playlist.isEmpty()) {
            stopPlayback(error)
            return
        }

        val mediaId = playlist.removeAt(0)
        val request = ++playbackRequest
        mutableState.update { it.copy(playbackUrl = null) }
        scope.launch {
            runCatching { media.media(mediaId).previewUrl ?: error("No recording URL") }
                .onSuccess { url ->
                    if (expected == identity && request == playbackRequest) {
                        mutableState.update {
                            it.copy(playbackUrl = url, playbackRevision = request, error = null)
                        }
                    }
                }.onFailure { error ->

                    if (request ==
                        playbackRequest
                    ) {
                        stopPlayback()
                        reportFailure(error, expected, "Recording playback is unavailable. Retry to refresh its URL.")
                    } else if (error is CancellationException) {
                        throw error
                    }
                }
        }
    }

    private fun submit(
        scope: CoroutineScope,
        action: VoiceReviewAction,
    ) {
        val expected = identity ?: return
        val runId = action.runIdentity() ?: return

        if (!canSubmit(action, runId)) return

        val viewed = state.value.tasks.first { it.run.id == runId }
        mutableState.update { it.copy(submitting = it.submitting + runId, error = null) }
        scope.launch {
            try {
                runCatching {
                    executeVerified(action, viewed, expected)
                    refresh(runId, expected)
                }.onFailure {
                    reportFailure(
                        it,
                        expected,
                        if (it is VoiceReviewConflict) {
                            it.message.orEmpty()
                        } else {
                            "The task action was not confirmed. GAIA will check its state without sending it again."
                        },
                    )
                }
            } finally {
                if (identity == expected) mutableState.update { it.copy(submitting = it.submitting - runId) }
            }
        }
    }

    private fun canSubmit(
        action: VoiceReviewAction,
        runId: String,
    ): Boolean {
        val task = state.value.tasks.firstOrNull { it.run.id == runId } ?: return false

        if (runId in state.value.submitting || task.run.status in TERMINAL) return false
        return when (action) {
            is VoiceReviewAction.Cancel -> true
            is VoiceReviewAction.Answer ->
                task.needsVoiceClarification() &&
                    action.text.isNotBlank() &&
                    runId !in state.value.unconfirmedAnswers
            else -> state.value.canDecide(action, task)
        }
    }

    private suspend fun executeVerified(
        action: VoiceReviewAction,
        viewed: RunRecovery,
        expected: String,
    ) {
        val fresh = runs.recovery(viewed.run.id)
        validate(fresh, viewed.run.id)
        requireCurrentReview(identity, expected)
        val prior = state.value.tasks.firstOrNull { it.run.id == fresh.run.id }
        if (action is VoiceReviewAction.Decision && !action.matches(prior)) approvalChanged()
        publish(fresh.withHydratedResult(prior, hydratedResults[fresh.run.id]), expected)

        if (fresh.latestSequence < viewed.latestSequence || fresh.run.status in TERMINAL) {
            throw VoiceReviewConflict("The task changed. Review its current state.")
        }

        if (action is VoiceReviewAction.Answer) {
            clarifications.answer(action, fresh, viewed, expected)
            return
        }

        if (action is VoiceReviewAction.Approve && fresh.needsVoiceClarification()) {
            throw VoiceReviewConflict("Answer the current question before approving this task.")
        }

        if (action is VoiceReviewAction.Decision) claimDecision(fresh, expected, action)
        runs.execute(action)
    }

    private suspend fun claimDecision(
        fresh: RunRecovery,
        expected: String,
        action: VoiceReviewAction.Decision,
    ) {
        val approval = action.reviewed
        if (approval != fresh.pendingApproval) approvalChanged()

        if (action is VoiceReviewAction.Approve && approval.approvalPreviewErrors.isNotEmpty()) {
            throw VoiceReviewConflict("A complete on-screen review is required for this task.")
        }
        if (!decisions.claim(action.runId, approval.approvalRequestId)) {
            throw VoiceReviewConflict("An earlier approval decision is still awaiting confirmation.")
        }
        // The observer may have moved on while the durable claim was being written.
        val latest = state.value.tasks.firstOrNull { it.run.id == action.runId }
        if (identity != expected || !action.matches(latest)) {
            decisions.clear(action.runId, approval.approvalRequestId)
            approvalChanged()
        }
        mutableState.update { it.copy(unconfirmedDecisions = it.unconfirmedDecisions + action.runId) }
    }

    private fun validate(
        recovery: RunRecovery,
        runId: String,
    ) {
        if (recovery.run.id != runId || recovery.run.conversationId != conversationId) {
            throw VoiceReviewConflict("Task state does not belong to this voice conversation.")
        }
    }

    private suspend fun reconcileDecision(
        recovery: RunRecovery,
        expected: String,
    ) {
        val marker = decisions.pending(recovery.run.id)

        if (marker == null) {
            if (expected == identity) mutableState.update { it.copy(unconfirmedDecisions = it.unconfirmedDecisions - recovery.run.id) }
            return
        }

        val resolved = recovery.run.status in TERMINAL || recovery.pendingApproval?.approvalRequestId != marker
        val previous = state.value.tasks.firstOrNull { it.run.id == recovery.run.id }

        if (previous != null && recovery.latestSequence < previous.latestSequence) return
        if (resolved) decisions.clear(recovery.run.id, marker)
        if (expected == identity) {
            mutableState.update {
                it.copy(
                    unconfirmedDecisions =
                        if (resolved) {
                            it.unconfirmedDecisions - recovery.run.id
                        } else {
                            it.unconfirmedDecisions +
                                recovery.run.id
                        },
                )
            }
        }
    }

    private fun reportFailure(
        error: Throwable,
        expected: String,
        message: String,
    ) {
        if (error is CancellationException) throw error
        if (identity == expected) mutableState.update { it.copy(error = message) }
    }
}

private val TERMINAL = setOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED)

private fun approvalChanged(): Nothing = throw VoiceReviewConflict("The approval changed. Review its current arguments before deciding.")

private fun VoiceReviewState.canDecide(
    action: VoiceReviewAction,
    task: RunRecovery,
) = action is VoiceReviewAction.Decision && task.run.id !in unconfirmedDecisions && action.matches(task)

private fun VoiceReviewAction.Decision.matches(task: RunRecovery?): Boolean {
    if (task == null || task.run.status in TERMINAL || task.pendingApproval != reviewed) return false
    return this !is VoiceReviewAction.Approve || (!task.needsVoiceClarification() && reviewed.hasVerifiedSchedules(schedules))
}

private data class ReviewBinding(
    val sessionId: String?,
    val conversationId: String?,
    val runIds: List<String>,
    val mediaIds: List<String>,
)

private class VoiceReviewConflict(
    message: String,
) : IllegalStateException(message)

private fun requireCurrentReview(
    current: String?,
    expected: String,
) {
    if (current != expected) throw CancellationException("Voice review changed")
}

private suspend fun RunRepository.execute(action: VoiceReviewAction) =
    when (action) {
        is VoiceReviewAction.Approve -> approve(action.runId, action.reviewed.approvalRequestId)
        is VoiceReviewAction.Reject -> reject(action.runId, action.reviewed.approvalRequestId)
        is VoiceReviewAction.Cancel -> cancel(action.runId)
        else -> Unit
    }

private fun RunRecovery.canReplace(prior: RunRecovery?): Boolean {
    if (prior == null) return true
    if (prior.latestSequence > latestSequence) return false

    return prior.run.status !in TERMINAL || run.status in TERMINAL
}

private fun RunRecovery.withHydratedResult(
    prior: RunRecovery?,
    hydratedResultId: String?,
): RunRecovery {
    val resultId = run.resultMessageId ?: return this

    if (hydratedResultId != resultId) return this
    if (prior == null || prior.run.id != run.id || prior.run.resultMessageId != resultId) return this

    return copy(
        partialContent = prior.partialContent,
        webSources = prior.webSources ?: webSources,
        conversationSources = prior.conversationSources,
    )
}

private fun VoiceReviewAction.runIdentity(): String? =
    when (this) {
        is VoiceReviewAction.Decision -> runId
        is VoiceReviewAction.Cancel -> runId
        is VoiceReviewAction.Answer -> runId
        else -> null
    }

private fun MutableStateFlow<VoiceReviewState>.previewSource(
    scope: CoroutineScope,
    action: VoiceReviewAction.Preview,
    conversations: ConversationRepository,
    identity: () -> String?,
) {
    val session = identity() ?: return
    update { it.copy(preview = null) }
    val source = action.source ?: return
    val task = value.tasks.firstOrNull { it.run.id == action.runId && source in it.conversationSources } ?: return
    val answer = task.run.resultMessageId ?: return
    val pending = SourcePreview(source)
    update { it.copy(preview = pending) }
    scope.launch {
        val result = conversations.preview(source, task.run.conversationId, answer)
        update { if (session == identity() && it.preview === pending) it.copy(preview = result) else it }
    }
}

private fun VoiceReviewState.taskInConversation(
    id: String,
    conversationId: String,
): RunRecovery? = tasks.firstOrNull { it.run.id == id && it.run.conversationId == conversationId }
