package com.gaiaframework.gaia.insights

import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal class BriefingPrompt(
    val count: Int,
    val answer: (Boolean) -> Unit,
)

internal data class BriefingAnswer(
    val accepted: Boolean,
    val idle: IdleCall,
)

private val affirmative =
    setOf("read my briefing", "yes go ahead", "yeah go ahead", "yes read my briefing", "yes please read my briefing")
private val spacing = Regex("\\s+")
private val VoiceSessionState.hasInput get() = inputLevel >= SIGNAL_THRESHOLD && outputLevel < SIGNAL_THRESHOLD

private fun VoiceCaption.follows(
    previous: VoiceCaption,
    expected: String,
) = speaker == expected && epoch == previous.epoch && index > previous.index

private fun VoiceCaption.normalized() =
    text
        .lowercase()
        .trim()
        .trimEnd('.', '!')
        .replace(",", "")
        .replace(spacing, " ")

private fun VoiceCaption.advances(previous: VoiceCaption?): Boolean {
    if (previous == null || previous == this) return true
    if (id != previous.id || messageId != previous.messageId || index != previous.index) return false
    return revision > previous.revision && epoch == previous.epoch
}

// Live captions are open revisions. Only an exact, fresh caller turn followed by
// an assistant boundary and stable silence can authorize reading anything aloud.
internal class SpokenConsent(
    private val prompt: VoiceCaption,
    private val existingIds: Set<String> = setOf(prompt.id),
) {
    private var heardInput = false
    private var caller: VoiceCaption? = null
    private var response: VoiceCaption? = null

    fun observe(state: VoiceSessionState): Turn {
        if (!validAudio(state)) return Turn.Reject
        val after = state.captions.takeLast(3).dropWhile { it.id != prompt.id }
        if (after.firstOrNull() != prompt) return Turn.Reject
        return when {
            after.size == 1 -> waitingForCaller()
            !acceptFragment(after[1]) -> Turn.Reject
            after.size == 2 -> if (response == null) Turn.Listening else Turn.Reject
            else -> completedTurn(state, after[2])
        }
    }

    private fun waitingForCaller() =
        when {
            caller != null -> Turn.Reject
            heardInput -> Turn.Listening
            else -> Turn.Pending
        }

    private fun validAudio(state: VoiceSessionState): Boolean {
        if (response != null && state.inputLevel >= SIGNAL_THRESHOLD) return false
        if (state.hasInput) heardInput = true
        return true
    }

    private fun acceptFragment(entry: VoiceCaption): Boolean {
        if (entry.id in existingIds || !heardInput || !entry.follows(prompt, "user")) return false
        if (!entry.advances(caller) || !continuesCaller(entry.normalized())) return false
        val phrase = entry.normalized()
        if (phrase.isBlank() || affirmative.none { it.startsWith(phrase) }) return false
        caller = entry
        return true
    }

    private fun continuesCaller(phrase: String) = phrase.startsWith(caller?.normalized().orEmpty())

    private fun completedTurn(
        state: VoiceSessionState,
        boundary: VoiceCaption,
    ): Turn {
        val spoken = requireNotNull(caller)
        if (boundary.id in existingIds || boundary.id == spoken.id || state.inputLevel >= SIGNAL_THRESHOLD) return Turn.Reject
        if (!boundary.follows(spoken, "assistant") || !boundary.advances(response)) return Turn.Reject
        response = boundary
        // Some providers finish the caller caption after the assistant has
        // started answering. Every revision must earn a fresh quiet interval.
        return state.idleCall()?.let { Turn.Quiet(it, spoken.normalized() in affirmative) } ?: Turn.Listening
    }

    fun observeCall(
        state: VoiceSessionState,
        call: Pair<String, String>,
    ) = if (state.activeCall() == call) observe(state) else Turn.Reject
}

internal sealed interface Turn {
    data object Pending : Turn

    data object Listening : Turn

    data object Reject : Turn

    data class Quiet(
        val idle: IdleCall,
        val affirmed: Boolean,
    ) : Turn {
        fun answer() = if (affirmed) BriefingAnswer(true, idle) else null
    }
}

internal class BriefingConsent {
    val visible = MutableStateFlow<BriefingPrompt?>(null)

    private suspend fun resolve(
        turn: Turn,
        prompt: BriefingPrompt,
        decision: CompletableDeferred<BriefingAnswer?>,
        latestTurn: () -> Turn,
    ) {
        if (turn != Turn.Pending) visible.compareAndSet(prompt, null)
        when (turn) {
            Turn.Reject -> decision.complete(null)
            is Turn.Quiet -> {
                delay(2_000)
                if (latestTurn() == turn) decision.complete(turn.answer())
            }
            else -> Unit
        }
    }

    suspend fun await(
        count: Int,
        idle: IdleCall,
        states: StateFlow<VoiceSessionState>,
    ): BriefingAnswer? =
        coroutineScope {
            val first = states.value
            if (first.idleCall() != idle) return@coroutineScope null
            val call = idle.conversationId to idle.sessionId
            val spoken = SpokenConsent(first.captions.last(), first.captions.map { it.id }.toSet())
            val decision = CompletableDeferred<BriefingAnswer?>()
            val prompt =
                BriefingPrompt(count) { accepted ->
                    if (states.value.idleCall() == idle && spoken.observe(states.value) == Turn.Pending) {
                        decision.complete(BriefingAnswer(accepted, idle))
                    }
                }
            visible.value = prompt
            val listener =
                launch {
                    states
                        .map { spoken.observeCall(it, call) }
                        .distinctUntilChanged()
                        .collectLatest { turn ->
                            resolve(turn, prompt, decision) { spoken.observeCall(states.value, call) }
                        }
                }
            try {
                decision.await()
            } finally {
                listener.cancel()
                visible.compareAndSet(prompt, null)
            }
        }
}
