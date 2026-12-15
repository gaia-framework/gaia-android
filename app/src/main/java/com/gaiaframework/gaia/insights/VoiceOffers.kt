package com.gaiaframework.gaia.insights

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.features.insightAccessChanged
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.insights.allowsInterruption
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Provider

private const val OFFER = "There is a time-sensitive item in your Insights. Would you like to review it?"
private const val SILENCE_MILLIS = 5_000L
private const val INTERVAL_SECONDS = 90L
private const val SIGNAL_THRESHOLD = 0.03f

internal data class IdleCall(
    val conversationId: String,
    val sessionId: String,
    val captionId: String,
    val revision: Long,
)

private fun VoiceSessionState.inCall(): Boolean {
    val active = live && connection == VoiceConnectionState.ACTIVE && mode == VoiceSessionMode.Call
    return active && !muted && !outputMuted
}

private fun VoiceSessionState.undisturbed(): Boolean {
    val interrupted = pendingText || recordingActive || typedInputs.lastOrNull()?.afterCaptionId == captions.lastOrNull()?.id
    val quiet = inputLevel < SIGNAL_THRESHOLD && outputLevel < SIGNAL_THRESHOLD
    return quiet && !interrupted
}

internal fun VoiceSessionState.idleCall(): IdleCall? {
    // Live captions stay partial. A changed revision restarts the silence check.
    val last = captions.lastOrNull()
    return if (inCall() && undisturbed() && last?.speaker == "assistant") {
        IdleCall(conversationId ?: return null, sessionId ?: return null, last.id, last.revision)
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
    ) {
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
            var lastSession: String? = null
            var nextCheck = 0L
            val idleCalls = states.map { it.idleCall() }.distinctUntilChanged()
            val withdrawals = events.events.filter { it.insightAccessChanged }.map { null }
            merge(idleCalls, withdrawals).collectLatest { idle ->
                if (idle == null) return@collectLatest
                delay(SILENCE_MILLIS)
                val now = states.value.durationSeconds
                if (lastSession == idle.sessionId && now < nextCheck) return@collectLatest
                lastSession = idle.sessionId
                nextCheck = now + INTERVAL_SECONDS
                try {
                    if (repository.canOffer()) speakIfGranted(repository, idle, states)
                } catch (_: InsightFailure) {
                    // An unavailable server or a revoked grant leaves the inbox as the only fallback.
                    return@collectLatest
                }
            }
        }

        private suspend fun InsightRepository.canOffer(): Boolean {
            val status = status()
            if (!status.canSpeak) return false
            val prefs = preferences()
            return status.allowsInterruption(prefs) && prefs.voice
        }

        private suspend fun speakIfGranted(
            repository: InsightRepository,
            idle: IdleCall,
            states: StateFlow<VoiceSessionState>,
        ) {
            val ready = CompletableDeferred<Int>()
            val voice = TextToSpeech(context) { ready.complete(it) }
            try {
                if (withTimeoutOrNull(3_000) { ready.await() } != TextToSpeech.SUCCESS) return
                if (voice.voice?.isNetworkConnectionRequired != false || states.value.idleCall() != idle) return
                val announcement = repository.offer(idle.conversationId, idle.sessionId)
                if (announcement == OFFER && states.value.idleCall() == idle) {
                    voice.speak(OFFER, TextToSpeech.QUEUE_FLUSH, null, "insight-offer")
                    delay(10_000)
                }
            } finally {
                voice.stop()
                voice.shutdown()
            }
        }
    }
