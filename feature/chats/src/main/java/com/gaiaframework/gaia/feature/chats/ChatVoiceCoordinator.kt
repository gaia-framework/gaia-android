package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceCallHistory
import com.gaiaframework.gaia.core.domain.voice.VoiceCallReview
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.domain.voice.VoiceEntryPlayback
import com.gaiaframework.gaia.core.domain.voice.VoiceRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.domain.voice.VoiceSessionHistory
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.domain.voice.control
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceInputImage
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Chat integration owns view lifetime; transport and task authority remain in domain services. */
class ChatVoiceCoordinator
    @Inject
    constructor(
        val sessions: VoiceSessions,
        private val repository: VoiceRepository? = null,
        private val review: VoiceCallReview? = null,
        private val history: VoiceSessionHistory? = null,
        val entryPlayback: VoiceEntryPlayback? = null,
        private val realtimeRepository: RealtimeRepository? = null,
    ) {
        val calls = VoiceCallHistory(repository)
        val reviewState = review?.state ?: MutableStateFlow(VoiceReviewState()).asStateFlow()
        val supportsSubagents: Boolean get() = review?.supportsSubagents == true
        val historyState = history?.state ?: MutableStateFlow(VoiceSessionState()).asStateFlow()
        val historyVisible = history?.visible ?: MutableStateFlow(false).asStateFlow()
        val historyReview = history?.reviewState ?: MutableStateFlow(VoiceReviewState()).asStateFlow()

        internal fun bind(
            scope: CoroutineScope,
            state: MutableStateFlow<ChatsUiState>,
        ) {
            entryPlayback?.bind(scope)
            review?.bind(scope, sessions.state)
            history?.bind(scope)
            scope.launch {
                sessions.state.collect { if (it.connection !in ENDED) history?.close() }
            }
            scope.launch {
                runCatching {
                    coroutineScope {
                        val models = async { repository?.models().orEmpty().filter { it.configured && it.compatible } }
                        val defaults = async { providerDefaults() }
                        models.await() to defaults.await()
                    }
                }.onSuccess { (models, defaults) -> state.update { it.copy(voiceModels = models, voiceDefaultModels = defaults) } }
                    .onFailure { if (it is CancellationException) throw it }
            }
        }

        private suspend fun providerDefaults(): Map<String, String> {
            val providers =
                try {
                    realtimeRepository?.providers().orEmpty()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Optional default metadata must not discard the independently available call catalog.
                    emptyList()
                }
            return providers.mapNotNull { provider -> provider.defaultModel?.let { provider.name to it } }.toMap()
        }

        fun control(
            scope: CoroutineScope,
            action: VoiceControlAction,
        ) {
            scope.launch { runCatching { sessions.control(action) }.onFailure { if (it is CancellationException) throw it } }
        }

        fun review(
            scope: CoroutineScope,
            action: VoiceReviewAction,
        ) {
            review?.act(scope, action)
        }

        fun openHistory(
            scope: CoroutineScope,
            sessionId: String,
            conversationId: String?,
        ): Boolean {
            if (history == null || conversationId == null || sessions.state.value.connection !in ENDED) return false
            history.open(scope, sessionId, conversationId)
            return true
        }

        fun closeHistory() = history?.close()

        fun reviewHistory(
            scope: CoroutineScope,
            action: VoiceReviewAction,
        ) {
            if (sessions.state.value.connection in ENDED) history?.act(scope, action)
        }

        internal fun beforeNavigation(
            action: ChatsAction,
            state: ChatsUiState,
        ) {
            val leaving = action.leavesVoice(state)

            if (leaving || action is ChatsAction.StartInlineVoice) {
                entryPlayback?.stop()
                history?.close()
            }

            if (leaving) calls.clear()
            if (leaving || action == ChatsAction.ConfirmDelete) leaveConversation(action, state)
        }

        internal fun onPoliciesRefreshed(
            previous: List<ConversationSummary>,
            latest: List<ConversationSummary>,
        ) {
            val id = sessions.state.value.conversationId ?: return
            val before = previous.firstOrNull { it.id == id } ?: return
            val now = latest.firstOrNull { it.id == id } ?: return
            if (before.fresh != now.fresh || before.workUpdates != now.workUpdates) beforePolicyChange(id)
        }

        internal fun beforePolicyChange(id: String) {
            val current = sessions.state.value
            if (current.conversationId == id && current.connection !in ENDED) sessions.stop()
        }

        private fun leaveConversation(
            action: ChatsAction,
            state: ChatsUiState,
        ) {
            val voice = sessions.state.value
            if (voice.connection in ENDED) return
            if (voice.conversationId == null) return
            if (action == ChatsAction.ConfirmDelete) {
                // A minimized call can belong to a different conversation than the selected pane.
                if (voice.conversationId == state.deleteCandidate?.id) sessions.stop()
            } else if (voice.conversationId == state.selectedConversationId && sessions.navigation?.retain(voice) != true) {
                sessions.stop()
            }
        }

        private companion object {
            val ENDED = setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)
        }

        internal fun acceptsText(state: ChatsUiState): Boolean {
            val voice = sessions.state.value
            val ownsCall = voice.live && voice.conversationId == state.selectedConversationId

            return ownsCall && voice.connection !in ENDED
        }

        internal fun sendText(
            scope: CoroutineScope,
            snapshot: ChatsUiState,
            onAccepted: () -> Unit,
            onFailure: () -> Unit,
        ) {
            if (!sessions.state.value.textContext) return

            val hasImages = snapshot.attachments.isNotEmpty() || snapshot.savedImages.isNotEmpty()

            if ((snapshot.draft.isBlank() && !hasImages) || sessions.state.value.pendingText) return
            scope.launch {
                runCatching {
                    sessions.sendInput(
                        snapshot.draft.ifBlank { "Describe these images." },
                        snapshot.attachments.map { VoiceInputImage(it.displayName, "data:${it.mimeType};base64,${it.base64}") },
                        snapshot.savedImages.map { it.mediaId },
                    )
                }.onSuccess { onAccepted() }
                    .onFailure { if (it is CancellationException) throw it else onFailure() }
            }
        }
    }

private fun ChatsAction.leavesVoice(state: ChatsUiState): Boolean =
    when (this) {
        is ChatsAction.SelectConversation, is ChatsAction.Initialize, is ChatsAction.BeginImageDraft,
        ChatsAction.NewChat, ChatsAction.BackToList,
        -> true
        ChatsAction.ConfirmDelete -> state.deleteCandidate?.id == state.selectedConversationId
        is ChatsAction.ScreenVisibilityChanged -> !visible
        else -> false
    }
