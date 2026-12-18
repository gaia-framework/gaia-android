package com.gaiaframework.gaia.insights

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.features.insightAccessChanged
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.WorkUpdates
import com.gaiaframework.gaia.core.model.insights.InsightVoiceOffer
import com.gaiaframework.gaia.core.model.insights.allowsInterruption
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Provider

private const val SILENCE_MILLIS = 5_000L
private const val INTERVAL_SECONDS = 90L
internal const val SIGNAL_THRESHOLD = 0.03f

internal data class IdleCall(
    val conversationId: String,
    val sessionId: String,
    val captionId: String,
    val revision: Long,
    val epoch: Int,
    val previousId: String?,
    val previousRevision: Long?,
)

private fun VoiceSessionState.inCall(): Boolean {
    val active = live && connection == VoiceConnectionState.ACTIVE && mode == VoiceSessionMode.Call
    return active && !muted && !outputMuted
}

internal fun VoiceSessionState.activeCall(): Pair<String, String>? {
    val interrupted = pendingText || recordingActive || typedInputs.lastOrNull()?.afterCaptionId == captions.lastOrNull()?.id
    if (!inCall() || interrupted) return null
    return (conversationId ?: return null) to (sessionId ?: return null)
}

internal fun VoiceSessionState.idleCall(): IdleCall? {
    // Live captions stay partial. A changed revision restarts the silence check.
    val last = captions.lastOrNull()
    val call = activeCall() ?: return null
    val quiet = inputLevel < SIGNAL_THRESHOLD && outputLevel < SIGNAL_THRESHOLD
    return if (quiet && last?.speaker == "assistant" && last.id != interruptedCaptionId) {
        val previous = captions.getOrNull(captions.lastIndex - 1)
        IdleCall(call.first, call.second, last.id, last.revision, last.epoch, previous?.id, previous?.revision)
    } else {
        null
    }
}

class VoiceOffers
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val sessions: SessionManager,
        private val events: UserEventRepository,
        private val voices: Provider<VoiceSessions>,
        private val insights: Provider<InsightRepository>,
        private val conversations: Provider<ConversationRepository>,
    ) {
        private val consent = BriefingConsent()
        internal val prompts: StateFlow<BriefingPrompt?> = consent.visible

        fun attach(owner: LifecycleOwner) {
            owner.lifecycleScope.launch {
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    sessions.state.collectLatest { session ->
                        if (session is AuthSessionState.SignedIn) observe(voices.get().state, insights.get())
                    }
                }
            }
        }

        private suspend fun observe(
            states: StateFlow<VoiceSessionState>,
            repository: InsightRepository,
        ) {
            states.monitorOffers(events.events) { idle -> offer(repository, idle, states) }
        }

        private suspend fun permitsVoiceOffer(id: String): Boolean {
            val policy =
                runCatching { conversations.get().conversation(id) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull() ?: return false
            return policy.id == id && policy.fresh == false && policy.workUpdates != WorkUpdates.OnRequest
        }

        private suspend fun offer(
            repository: InsightRepository,
            idle: IdleCall,
            states: StateFlow<VoiceSessionState>,
        ) {
            try {
                val status = repository.status()
                if (!status.canSpeak) return
                val prefs = repository.preferences()
                if (!status.allowsInterruption(prefs) || !prefs.voice) return
                if (!permitsVoiceOffer(idle.conversationId) || states.value.idleCall() != idle) return
                withLocalSpeech(context) { speak ->
                    // The server verifies the call and opt-in before it reads any personal evidence.
                    VoiceBriefing(repository, states, consent, speak).run(idle, status.continuityEnabled)
                }
            } catch (_: InsightFailure) {
                // A missing grant or unavailable server leaves the item in Insights.
                return
            }
        }
    }

private val UserEvent.interruptsOffer: Boolean get() = insightAccessChanged || family == "conversation"

internal suspend fun StateFlow<VoiceSessionState>.monitorOffers(
    events: Flow<UserEvent>,
    check: suspend (IdleCall) -> Unit,
) {
    var lastAttempt: IdleCall? = null
    var nextCheck = 0L
    val calls = map { it.activeCall() }.distinctUntilChanged()
    // Cancel pending playback on any access change, then observe the call again.
    // A later turn must pass a new silence interval and permission check.
    val changes = events.filter { it.interruptsOffer }.map { value.activeCall() }
    merge(calls, changes).collectLatest { call ->
        if (call == null) return@collectLatest
        map { it.idleCall() }.distinctUntilChanged().collect { idle ->
            if (idle == null || idle.sessionId != call.second || idle.conversationId != call.first) return@collect
            val previous = lastAttempt
            if (
                previous?.sessionId == idle.sessionId &&
                (previous.captionId == idle.captionId || value.durationSeconds < nextCheck)
            ) {
                return@collect
            }
            whileQuiet(idle) { delay(SILENCE_MILLIS) } ?: return@collect
            lastAttempt = idle
            nextCheck = value.durationSeconds + INTERVAL_SECONDS
            check(idle)
        }
    }
}

internal class VoiceBriefing(
    private val repository: InsightRepository,
    private val states: StateFlow<VoiceSessionState>,
    private val consent: BriefingConsent,
    private val speak: suspend (String) -> Boolean,
) {
    suspend fun run(
        idle: IdleCall,
        allowBriefing: Boolean,
    ) {
        val response = withTimeoutOrNull(60_000) { request(idle, allowBriefing) } ?: return
        states.whileQuiet(response.first) { speak(response.second) }
    }

    private suspend fun request(
        idle: IdleCall,
        allowBriefing: Boolean,
    ): Pair<IdleCall, String>? {
        val offer =
            states.whileQuiet(idle) {
                val value = repository.offer(idle.conversationId, idle.sessionId, allowBriefing)
                value?.takeIf { states.value.idleCall() == idle && speak(it.prompt) }
            }
        if (offer !is InsightVoiceOffer.Briefing || !allowBriefing) return null
        val answer = consent.await(offer.count, idle, states) ?: return null
        val text =
            states.whileQuiet(answer.idle) {
                repository.answerOffer(idle.conversationId, idle.sessionId, offer, answer.accepted)
            }
        return if (answer.accepted && text != null) answer.idle to text else null
    }
}

private suspend fun <T> StateFlow<VoiceSessionState>.whileQuiet(
    idle: IdleCall,
    block: suspend () -> T,
): T? =
    coroutineScope {
        if (value.idleCall() != idle) return@coroutineScope null
        val interrupted = async { first { it.idleCall() != idle } }
        val pending = async { block() }
        try {
            select {
                interrupted.onAwait { null }
                pending.onAwait { it }
            }
        } finally {
            interrupted.cancel()
            pending.cancel()
        }
    }
