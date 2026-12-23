package com.gaiaframework.gaia.feature.chats

import androidx.lifecycle.SavedStateHandle
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.HistoryUnavailable
import com.gaiaframework.gaia.core.domain.chat.MessagePage
import com.gaiaframework.gaia.core.domain.chat.PageRequest
import com.gaiaframework.gaia.core.domain.chat.StalePage
import com.gaiaframework.gaia.core.domain.chat.preview
import com.gaiaframework.gaia.core.domain.chat.transcript
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSource
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.SourcePreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

enum class TranscriptDirection {
    Older,
    Newer,
    Latest,
}

data class TranscriptWindow(
    val pages: List<MessagePage> = emptyList(),
    val loading: TranscriptDirection? = null,
    val failed: TranscriptDirection? = null,
    val latestRequest: Int = 0,
) {
    val older get() = pages.firstOrNull()?.older
    val newer get() = pages.lastOrNull()?.newer
    val atLatest get() = pages.lastOrNull()?.atLatest != false
    val following get() = atLatest && loading == null

    fun merge(
        page: MessagePage,
        direction: TranscriptDirection,
    ): TranscriptWindow {
        val retained =
            when (direction) {
                TranscriptDirection.Older -> (listOf(page) + pages).take(3)
                TranscriptDirection.Newer -> (pages + page).takeLast(3)
                TranscriptDirection.Latest -> listOf(page)
            }
        return copy(pages = retained, loading = null, failed = null)
    }

    fun rows(
        incoming: MessagePage,
        pending: List<ConversationMessage>,
    ): List<ConversationMessage> {
        val rows = linkedMapOf<String, ConversationMessage>()
        pages.forEach { page -> page.messages.forEach { rows[it.id] = it } }
        // The newest response wins across a page overlap, independent of scroll direction.
        incoming.messages.forEach { rows[it.id] = it }
        pending.forEach { rows.putIfAbsent(it.id, it) }
        return rows.values.toList()
    }
}

internal val ChatsUiState.hasNewerMessages: Boolean
    get() {
        val latest = window.pages.lastOrNull()?.latest ?: return false
        val summary = conversations.firstOrNull { it.id == selectedConversationId }
        return (summary?.latestMessageSequence ?: 0) > latest
    }

internal class ConversationContinuity(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<ChatsUiState>,
    private val repository: ConversationRepository,
    private val visible: () -> Boolean,
    private val refreshList: () -> Unit,
    private val lostAccess: (String) -> Unit,
) {
    private var fetch: Job? = null
    private var previewJob: Job? = null
    private var read: Job? = null
    private var acknowledged = 0L
    private var through = 0L
    private var firstVisible: String? = null
    var readingAnchor: String? = null
        private set
    private var generation = 0L

    fun handle(
        action: ChatsAction.History,
        saved: SavedStateHandle,
        open: (String, String) -> Unit,
    ) {
        when (action) {
            is ChatsAction.Pin -> state.pin(scope, repository, action)
            is ChatsAction.Page -> navigate(action.direction)
            is ChatsAction.Viewed -> {
                viewed(action)
                if (canRead(action.id)) {
                    saved[READING_CHAT] = action.id
                    saved[READING_ANCHOR] = readingAnchor
                }
            }
            is ChatsAction.Preview -> preview(action.source, action.answer)
            ChatsAction.OpenSource ->
                state.value.preview?.message?.let { message ->
                    message.conversationId?.let { open(it, message.id) }
                }
        }
    }

    fun reset() {
        generation++
        fetch?.cancel()
        previewJob?.cancel()
        read?.cancel()
        firstVisible = null
        readingAnchor = null
        acknowledged = 0L
        through = 0L
    }

    fun refresh(id: String) {
        val current = state.value
        val anchor = if (current.window.pages.isEmpty()) current.sourceMessageId ?: current.restoreAnchor else readingAnchor
        load(id, TranscriptDirection.Latest, anchor)
    }

    fun admittedVoice(
        id: String,
        saved: SavedStateHandle,
    ) {
        leaveReadingPosition(saved)
        load(id, TranscriptDirection.Latest, jump = true)
    }

    private fun leaveReadingPosition(saved: SavedStateHandle) {
        readingAnchor = null
        firstVisible = null
        saved.remove<String>(READING_ANCHOR)
    }

    /** Admit the optimistic row only beside the real tail. Never change the window on a failed send. */
    fun admitted(
        started: ChatRunStart,
        submittedDraft: String,
        saved: SavedStateHandle,
    ): ChatsUiState {
        val current = state.value
        val jump = !current.window.following || current.hasNewerMessages
        if (jump) reset()
        leaveReadingPosition(saved)
        val next =
            state.updateAndGet {
                val tail = if (jump) it.clearTranscript() else it
                // A detached window issues its scroll request when the fresh page arrives.
                val request = if (jump) it.window.latestRequest else it.window.latestRequest + 1
                val window = tail.window.copy(latestRequest = request)
                optimisticRunState(tail.copy(window = window, sourceMessageId = null, restoreAnchor = null), started, submittedDraft)
            }
        if (jump) navigate(TranscriptDirection.Latest)
        return next
    }

    fun onSummaries(values: List<ConversationSummary>) {
        val current = state.value
        val id = current.visibleConversationId(visible()) ?: return
        val newest = values.firstOrNull { it.id == id }?.latestMessageSequence ?: return
        val known =
            current.window.pages
                .lastOrNull()
                ?.latest ?: return
        if (newest <= known || current.isSending || current.preview != null) return
        if (current.window.following && readingAnchor == null) refresh(id)
    }

    fun navigate(direction: TranscriptDirection) {
        val current = state.value
        val id = current.selectedConversationId ?: return
        if (current.window.loading != null) return
        load(id, direction, jump = direction == TranscriptDirection.Latest)
    }

    private fun load(
        id: String,
        direction: TranscriptDirection,
        anchor: String? = null,
        jump: Boolean = false,
    ) {
        val current = state.value
        val request = current.window.request(direction, anchor) ?: return
        val supported = current.conversations.firstOrNull { it.id == id }?.messagePagingSupported
        val token = ++generation
        fetch?.cancel()
        state.update { it.copy(window = it.window.copy(loading = direction, failed = null)) }
        fetch =
            scope.launch {
                try {
                    val (page, replacement) = fetchPage(id, request, supported, direction)
                    if (token == generation && state.value.selectedConversationId == id) {
                        state.update { it.applyPage(page, replacement, jump) }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: HistoryUnavailable) {
                    if (token == generation) lostAccess(id)
                } catch (_: Exception) {
                    if (token == generation) {
                        state.update { it.copy(isLoadingMessages = false, window = it.window.copy(loading = null, failed = direction)) }
                    }
                }
            }
    }

    private fun TranscriptWindow.request(
        direction: TranscriptDirection,
        anchor: String?,
    ): PageRequest? {
        return when (direction) {
            TranscriptDirection.Older -> PageRequest(before = older ?: return null)
            TranscriptDirection.Newer -> PageRequest(after = newer ?: return null)
            TranscriptDirection.Latest -> PageRequest(around = anchor)
        }
    }

    private suspend fun fetchPage(
        id: String,
        request: PageRequest,
        supported: Boolean?,
        direction: TranscriptDirection,
    ): Pair<MessagePage, TranscriptDirection> =
        try {
            repository.transcript(id, request, supported) to direction
        } catch (_: StalePage) {
            val retry = PageRequest(around = firstVisible ?: request.around)
            repository.transcript(id, retry, true) to TranscriptDirection.Latest
        }

    fun viewed(action: ChatsAction.Viewed) {
        val current = state.value
        if (!canRead(action.id)) return
        val rows = current.messages.filter { it.id in action.ids && it.sequence != null }
        firstVisible = rows.firstOrNull()?.id ?: return
        readingAnchor = firstVisible.takeUnless { current.window.atLatest && current.messages.lastOrNull()?.id in action.ids }
        val summary = current.conversations.firstOrNull { it.id == action.id } ?: return
        advanceBoundary(rows, summary)
        if (through > acknowledged && read?.isActive != true) read = scope.launch { acknowledge(action.id) }
    }

    private fun canRead(id: String): Boolean = state.value.visibleConversationId(visible()) == id && state.value.preview == null

    private fun advanceBoundary(
        rows: List<ConversationMessage>,
        summary: ConversationSummary,
    ) {
        acknowledged = maxOf(acknowledged, summary.lastReadMessageSequence ?: 0)
        through = maxOf(through, acknowledged)
        rows.forEach { row ->
            val sequence = checkNotNull(row.sequence)
            if (sequence == through + 1) through = sequence
        }
    }

    private suspend fun acknowledge(id: String) {
        while (through > acknowledged && canRead(id)) {
            val boundary = through
            try {
                repository.markRead(id, boundary)
                currentCoroutineContext().ensureActive()
                acknowledged = boundary
                refreshList()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Never infer that a failed receipt was accepted.
                break
            }
        }
    }

    fun preview(
        source: ConversationSource?,
        answer: String?,
    ) {
        val current = state.value
        previewJob?.cancel()
        state.update { it.copy(preview = null) }
        val origin = current.selectedConversationId ?: return
        if (source == null || current.fresh != false || answer == null) return
        if (current.timeline().none { it.message.id == answer && source in it.message.conversationSources }) return
        val pending = SourcePreview(source)
        state.update { it.copy(preview = pending) }
        previewJob =
            scope.launch {
                val result = repository.preview(source, origin, answer)
                state.update {
                    if (it.preview === pending && it.fresh != true) it.copy(preview = result) else it
                }
            }
    }
}

private fun ChatsUiState.applyPage(
    page: MessagePage,
    direction: TranscriptDirection,
    jump: Boolean,
): ChatsUiState {
    val next = window.merge(page, direction)
    val pending = outstandingTriggers(next, page)
    val rows = next.rows(page, pending)
    val ids = rows.mapTo(hashSetOf()) { it.id }
    val saved = withSavedMessages(rows)
    return saved.copy(
        window = if (jump) next.copy(latestRequest = next.latestRequest + 1) else next,
        pendingTriggerId = pending.firstOrNull()?.id,
        sourceMessageId = sourceMessageId.takeUnless { jump || (direction != TranscriptDirection.Latest && it !in ids) },
        restoreAnchor = restoreAnchor.takeUnless { jump },
        presentationAliases = saved.presentationAliases.filterKeys { it in ids },
    )
}

private fun ChatsUiState.outstandingTriggers(
    next: TranscriptWindow,
    page: MessagePage,
): List<ConversationMessage> {
    val id = pendingTriggerId ?: return emptyList()
    if (page.messages.any { it.id == id }) return emptyList()
    val complete = resultMessageId?.let { result -> page.messages.any { it.id == result } } == true
    // A legacy run may have no canonical trigger ID. Only retire its local placeholder
    // after the authoritative tail has caught up with the result for this run.
    if (id.startsWith("local:") && next.atLatest && complete) return emptyList()
    return messages.filter { it.id == id && it.sequence == null }
}

internal fun ConversationSummary.withKnownPin(previous: ConversationSummary?): ConversationSummary {
    // A navigation summary without a pin revision explicitly disables pins.
    if (messagePagingSupported != null && pinRevision == null) return this
    val known = previous?.pinRevision ?: return this
    if ((pinRevision ?: -1) > known) return this
    return copy(pinRevision = known, pinnedAt = previous.pinnedAt)
}

internal fun MutableStateFlow<ChatsUiState>.pin(
    scope: CoroutineScope,
    repository: ConversationRepository,
    action: ChatsAction.Pin,
) {
    val id = action.id
    val current = value.conversations.firstOrNull { it.id == id } ?: return
    if (id in value.pinning || current.pinRevision != action.revision) return
    update { it.copy(pinning = it.pinning + id, conversationListError = null) }
    scope.launch {
        try {
            val saved = repository.pin(id, action.pinned, action.revision)
            update { it.acceptPin(saved) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            val confirmed =
                runCatching { repository.conversation(id) }.getOrElse {
                    if (it is CancellationException) throw it
                    null
                }
            update {
                val latest = confirmed?.takeIf { row -> row.id == id }?.let(it::acceptPin) ?: it
                if (latest.conversations.any(action::isConfirmedBy)) {
                    latest
                } else {
                    latest.copy(conversationListError = "Pin change could not be confirmed. Check the chat and try again.")
                }
            }
        } finally {
            update { it.copy(pinning = it.pinning - id) }
        }
    }
}

// A response can be lost after the server commits. Only a newer revision can confirm the request.
private fun ChatsAction.Pin.isConfirmedBy(row: ConversationSummary): Boolean =
    row.id == id && (row.pinRevision ?: -1) > revision && (row.pinnedAt != null) == pinned

private fun ChatsUiState.acceptPin(saved: ConversationSummary): ChatsUiState =
    copy(
        conversations =
            conversations.map { row ->
                if (row.id == saved.id && row.pinRevision != null) {
                    row.copy(pinRevision = saved.pinRevision, pinnedAt = saved.pinnedAt).withKnownPin(row)
                } else {
                    row
                }
            },
    )

internal fun ChatsUiState.clearTranscript(): ChatsUiState =
    copy(
        messages = emptyList(),
        window = TranscriptWindow(),
        restoreAnchor = null,
        preview = null,
        presentationAliases = emptyMap(),
        pendingTriggerId = null,
        isLoadingMessages = false,
        streamedSources = emptyList(),
    )
