package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.RunInspectionRepository
import com.gaiaframework.gaia.core.model.InspectionConfiguration
import com.gaiaframework.gaia.core.model.RunFeedback
import com.gaiaframework.gaia.core.model.RunInspection
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class InspectionState(
    val owner: Long? = null,
    val enabled: Boolean = false,
    val path: List<String> = emptyList(),
    val run: RunInspection? = null,
    val busy: Boolean = false,
    val notice: String? = null,
    val export: String? = null,
) {
    val current: String? get() = path.lastOrNull()
}

/** In-memory, owned by the chat ViewModel. A navigation or account change supersedes pending network responses. */
internal class RunInspectorController(
    private val repository: RunInspectionRepository,
    private val scope: CoroutineScope,
    private val voice: StateFlow<VoiceSessionState>? = null,
) {
    private val mutable = MutableStateFlow(InspectionState())
    val state = mutable.asStateFlow()
    private var request: Job? = null
    var experience: ChatExperience? = null
        private set

    var visible = false
        set(value) {
            field = value
            experience?.visible = value
        }

    init {
        scope.launch {
            repository.sessions.collectLatest { owner ->
                request?.cancel()
                experience = null
                mutable.value = InspectionState()
                if (owner != null) startSession(owner, this)
            }
        }
    }

    private suspend fun startSession(
        owner: Long,
        parent: CoroutineScope,
    ) {
        val config = runCatching { repository.configuration(owner) }.getOrDefault(InspectionConfiguration())
        currentCoroutineContext().ensureActive()
        if (!repository.isCurrent(owner)) return
        if (config.sampleRate > 0) {
            experience =
                ChatExperience(parent, config.sampleRate) { samples ->
                    if (repository.isCurrent(owner)) repository.experience(owner, samples)
                }
        }
        experience?.visible = visible
        mutable.value = InspectionState(owner = owner, enabled = config.inspectionEnabled)
        if (experience != null && voice != null) observePlayout(voice)
    }

    private suspend fun observePlayout(sessions: StateFlow<VoiceSessionState>) {
        var observed = sessions.value.takeIf { it.firstPcmPlayoutMs != null }?.sessionId
        sessions.collect { session ->
            val id = session.sessionId
            val latency = session.firstPcmPlayoutMs
            if (latency != null && id != null && id != observed) {
                observed = id
                experience?.voicePlayback(latency)
            }
        }
    }

    fun show(runId: String) {
        if (!state.value.enabled || runId.isBlank()) return
        val path = state.value.path
        val existing = path.indexOf(runId)
        load(if (existing < 0) (path + runId).takeLast(32) else path.take(existing + 1))
    }

    fun close() {
        request?.cancel()
        mutable.update { InspectionState(owner = it.owner, enabled = it.enabled) }
    }

    fun back() {
        val path = state.value.path
        if (path.size > 1) load(path.dropLast(1)) else close()
    }

    fun refresh() {
        if (state.value.current != null && !state.value.busy) load(state.value.path)
    }

    private fun load(path: List<String>) {
        val current = state.value
        val owner = current.owner ?: return
        if (!repository.isCurrent(owner)) return
        request?.cancel()
        mutable.value = current.copy(path = path, run = current.run?.takeIf { it.runId == path.last() }, busy = false, export = null)
        perform("Run details are unavailable. Try refreshing.") { session, id ->
            val run = repository.inspect(session, id)
            check(run.runId == id)
            copy(run = run)
        }
    }

    fun rate(feedback: RunFeedback) {
        val run = state.value.run ?: return
        if (!run.canRate || feedback == run.feedback) return
        perform("Feedback could not be saved. Try again.") { session, id ->
            repository.feedback(session, id, feedback)
            copy(run = run.copy(feedback = feedback), notice = "Feedback saved.")
        }
    }

    fun export() {
        if (state.value.run == null) return
        perform("Could not retrieve the evaluation sample.") { session, id ->
            copy(export = repository.sample(session, id))
        }
    }

    fun takeExport(owner: Long): String? {
        val result = state.value.takeIf { it.owner == owner && repository.isCurrent(owner) }?.export
        mutable.update { it.copy(export = null) }
        return result
    }

    fun isCurrent(owner: Long): Boolean = state.value.owner == owner && repository.isCurrent(owner)

    fun notice(text: String) {
        mutable.update { it.copy(notice = text) }
    }

    private fun perform(
        failure: String,
        action: suspend InspectionState.(Long, String) -> InspectionState,
    ) {
        val value = state.value
        val owner = value.owner ?: return
        val id = value.current ?: return
        if (value.busy || !isCurrent(owner)) return
        val pending = value.copy(busy = true, notice = null)
        mutable.value = pending
        request =
            scope.launch {
                val result = runCatching { pending.action(owner, id) }.getOrElse { pending.copy(notice = failure) }
                currentCoroutineContext().ensureActive()
                if (isCurrent(owner) && state.value.current == id) mutable.value = result.copy(busy = false)
            }
    }
}

internal val RunInspection.canRate: Boolean
    get() = feedbackEnabled && status in setOf("completed", "failed", "cancelled")
