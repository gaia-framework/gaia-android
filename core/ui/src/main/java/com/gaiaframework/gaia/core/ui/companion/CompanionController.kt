package com.gaiaframework.gaia.core.ui.companion

import android.animation.ValueAnimator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.domain.companion.CompanionService
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.BackgroundCompanion
import com.gaiaframework.gaia.core.model.ChatCompanion
import com.gaiaframework.gaia.core.model.CompanionPreferences
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunExecutionPause
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal val LocalCompanion = compositionLocalOf<CompanionController?> { null }

internal val Run.finished: Boolean
    get() = status in setOf(RunStatus.CANCELLED, RunStatus.FAILED, RunStatus.COMPLETED)

internal val Run.approval: Boolean
    get() =
        !finished &&
            statusDetail != "cancelling" &&
            (status == RunStatus.WAITING_FOR_APPROVAL || statusDetail == "waiting_for_approval")

internal val Run.needsInput: Boolean
    get() = !finished && (approval || RunExecutionPause.from(status, statusDetail) != null || statusDetail == "waiting_for_voice_context")

private fun Run.withPendingApproval(pending: Boolean): Run =
    if (pending && !finished && statusDetail != "cancelling") copy(status = RunStatus.WAITING_FOR_APPROVAL) else this

internal val VoiceSessionState.call: Boolean
    get() = mode != VoiceSessionMode.Translation && connection != VoiceConnectionState.IDLE && connection != VoiceConnectionState.FAILED

private fun CompanionPreferences.tracksWork() = enabled && (background != BackgroundCompanion.Off || text != ChatCompanion.Off)

private val CompanionPreferences.animated get() = enabled && !still

/** One local admission callback, bound to the signed-in controller that handled Send. */
fun interface CompanionSubmission {
    fun admit(
        run: Run,
        hasText: Boolean,
    )
}

@Composable
fun rememberCompanionSubmission(): () -> CompanionSubmission? {
    val controller = LocalCompanion.current
    return remember(controller) { { controller?.capture() } }
}

internal data class Work(
    val run: Run,
    val consent: Long? = null,
    val started: Long = System.currentTimeMillis(),
    val ended: Long? = null,
    val tool: Boolean = false,
    val completionSeen: Boolean = false,
    val shownAt: Long? = null,
    val activeSince: Long = started,
) {
    val priority: Int
        get() =
            when {
                run.approval -> 4
                run.needsInput -> 3
                ended != null -> 2
                else -> 1
            }

    fun expired(now: Long): Boolean =
        when {
            run.needsInput -> false
            ended == null -> now - activeSince >= 3_600_000
            completionSeen -> now - ended >= 6500
            shownAt != null -> now - shownAt >= 6500
            // Give results queued behind a long call a chance to appear, within this signed-in session.
            else -> now - ended >= 7_200_000
        }

    fun background(
        mode: BackgroundCompanion,
        now: Long,
    ): Boolean =
        when {
            mode == BackgroundCompanion.Off || expired(now) -> false
            ended != null -> !completionSeen
            run.needsInput -> true
            else -> mode == BackgroundCompanion.All && now - started >= 3000
        }
}

/** Incoming and departing destinations can show the same chat during navigation. */
internal class VisibleConversations {
    private class Pane(
        val id: String,
    )

    private val panes = mutableStateListOf<Pane>()
    val current: String? get() = panes.lastOrNull()?.id

    operator fun contains(id: String): Boolean = panes.any { it.id == id }

    fun attach(id: String): () -> Unit {
        val pane = Pane(id)
        panes.add(pane)
        return { panes.remove(pane) }
    }
}

/** Retained by the signed-in ViewModel. No call transport or stream ownership here. */
class CompanionController(
    private val service: CompanionService,
    internal val voice: VoiceSessions,
    private val read: suspend (String) -> Run,
    private val scope: CoroutineScope,
    private val motionAllowed: () -> Boolean = ValueAnimator::areAnimatorsEnabled,
) {
    private var released = false
    private var consent = 0L
    internal var preferences by mutableStateOf<CompanionPreferences?>(null)
        private set
    internal var unavailable by mutableStateOf(false)
        private set
    internal var visibleCall by mutableStateOf(false)
        private set
    internal var activation by mutableStateOf(VoiceActivation())
        private set

    private fun resetVoice() {
        voiceDirector.reset()
        activation = if (visibleCall) VoiceActivation(voice.state.value) else VoiceActivation()
    }

    internal fun showCall(show: Boolean) {
        val changed = visibleCall != show
        visibleCall = show
        if (changed) resetVoice()
        voice.navigation?.minimizedControlsAvailable = show
    }

    fun release() {
        released = true
        tasks.clear()
        val retained = visibleCall && voice.state.value.call
        showCall(false)
        if (retained) voice.stop()
    }

    internal var callPanels by mutableStateOf(0)
    internal val conversations = VisibleConversations()
    internal var inlineOwner by mutableStateOf<String?>(null)
        private set
    internal val voiceDirector = CompanionDirector(service)
    internal val chatDirector = CompanionDirector(service)
    internal var lastDecision = 0L
    internal val tasks = mutableStateListOf<Work>()
    internal var now by mutableStateOf(System.currentTimeMillis())
    internal val textEnabled get() = preferences?.let { it.enabled && it.text != ChatCompanion.Off } == true

    init {
        load()
        scope.launch {
            voice.state.map { it.call }.distinctUntilChanged().collect { active ->
                val session = voice.state.value
                inlineOwner = session.inlineOwner(conversations.current)
                showCall(active && preferences?.let { it.enabled && it.auto } == true)
            }
        }
    }

    internal fun load() {
        unavailable = false
        scope.launch {
            preferences = optional { service.load() }
            unavailable = preferences == null
            showCall(voice.state.value.call && preferences?.let { it.enabled && it.auto } == true)
        }
    }

    internal fun change(value: CompanionPreferences) {
        // If a call is already minimized, keep its native controls until it is restored or ended.
        if (!value.enabled && callPanels > 0) showCall(false)
        if (!value.tracksWork()) tasks.clear()
        val reset = value.personalize != preferences?.personalize || value.style != preferences?.style
        updateTextConsent(value)
        // Minimized controls can outlive the animation. Re-enabling it starts a
        // new caption window even when the floating controls never disappeared.
        if (value.animated != preferences?.animated) {
            resetVoice()
        } else if (reset) {
            voiceDirector.reset()
        }
        preferences = value
        service.save(value)
    }

    private fun updateTextConsent(value: CompanionPreferences) {
        val previous = preferences ?: return
        val revoked = value.animated != previous.animated || value.personalize != previous.personalize || value.text != previous.text
        if (revoked) consent++
        if (revoked || value.style != previous.style) chatDirector.reset()
    }

    private fun allowedConsent(): Long? {
        val prefs = preferences ?: return null
        return consent.takeIf { !released && prefs.animated && prefs.text == ChatCompanion.Expressive && motionAllowed() }
    }

    internal fun capture(): CompanionSubmission? {
        if (released || preferences?.tracksWork() != true) return null
        val captured = allowedConsent()
        return CompanionSubmission { run, hasText ->
            val authorized = captured?.takeIf { hasText && it == allowedConsent() }
            start(Work(run, authorized))
        }
    }

    internal fun canDirect(
        work: Work,
        prefs: CompanionPreferences,
    ): Boolean =
        work.consent != null &&
            work.consent == allowedConsent() &&
            prefs == preferences &&
            !visibleCall &&
            conversations.current == work.run.conversationId &&
            tasks.any { it.matches(work) }

    private fun start(work: Work) {
        val prefs = preferences ?: return
        if (released || !prefs.tracksWork()) return
        val run = work.run
        if (run.finished || run.parentRunId != null) return
        tasks.removeAll { it.run.conversationId == run.conversationId }
        if (tasks.size >= 12) {
            val lowest = tasks.minBy { it.priority }
            if (lowest.priority > work.priority) return
            tasks.remove(lowest)
        }
        tasks.add(work)
    }

    internal fun displayed(
        work: Work,
        at: Long = System.currentTimeMillis(),
    ) {
        val index = tasks.indexOf(work)
        if (work.ended == null || work.shownAt != null || work.expired(at)) return
        if (index >= 0) tasks[index] = work.copy(shownAt = at)
    }

    internal fun observe(
        run: Run,
        tool: Boolean = false,
    ) {
        val index = tasks.indexOfFirst { it.run.id == run.id && it.run.conversationId == run.conversationId }
        if (index < 0) return
        val before = tasks[index]
        val visible = run.conversationId in conversations
        if (before.ended != null) {
            if (visible && !before.completionSeen) tasks[index] = before.copy(completionSeen = true)
            return
        }
        val observedAt = System.currentTimeMillis()
        tasks[index] =
            before.copy(
                run = run,
                ended = observedAt.takeIf { run.finished },
                tool = tool,
                completionSeen = visible && run.finished,
                activeSince = if (before.run.needsInput) observedAt else before.activeSince,
            )
    }

    internal fun dismiss(work: Work) {
        tasks.removeAll { it.run.id == work.run.id }
    }

    fun forgetConversation(id: String) {
        tasks.removeAll { it.run.conversationId == id }
    }

    private suspend fun refresh(work: Work) {
        val result = optional { read(work.run.id) } ?: return
        if (work.run.conversationId in conversations || !tasks.contains(work)) return
        if (result.id == work.run.id && result.conversationId == work.run.conversationId) observe(result)
    }

    internal suspend fun monitor() {
        var lastPoll = 0L
        while (tasks.isNotEmpty()) {
            now = System.currentTimeMillis()
            tasks.removeAll { it.expired(now) }
            val pending = tasks.filter { it.ended == null && it.run.conversationId !in conversations }
            if (now - lastPoll >= 4000 && preferences?.background != BackgroundCompanion.Off) {
                lastPoll = now
                for (work in pending) refresh(work)
            }
            delay(400)
        }
    }
}

// Realtime reports call mode and audio levels, but has no GAIA Live room ID.
internal fun VoiceSessionState.inlineOwner(current: String?): String? =
    if (call && mode == VoiceSessionMode.Inline) conversationId ?: current else null

@Composable
fun companionCallIsElsewhere(
    session: VoiceSessionState,
    conversationId: String?,
): Boolean {
    val controller = LocalCompanion.current ?: return false
    if (!controller.visibleCall || !session.call) return false
    val owner = session.inlineOwner(controller.inlineOwner)
    return owner == null || owner != conversationId
}

@Composable
fun CompanionHost(
    controller: CompanionController,
    content: @Composable () -> Unit,
) {
    val owner = LocalLifecycleOwner.current
    if (controller.tasks.isNotEmpty()) {
        LaunchedEffect(controller, owner, controller.preferences?.background) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { controller.monitor() }
        }
    }
    CompositionLocalProvider(LocalCompanion provides controller, content = content)
}

@Composable
fun CompanionConversation(
    id: String?,
    runs: List<Run>,
    active: String?,
    approval: Boolean,
    tool: Boolean,
) {
    val controller = LocalCompanion.current ?: return
    if (id == null) return
    DisposableEffect(controller, id) {
        val detach = controller.conversations.attach(id)
        onDispose { detach() }
    }
    val work = controller.tasks.firstOrNull { it.run.conversationId == id } ?: return
    val current = runs.firstOrNull { it.id == work.run.id } ?: return
    LaunchedEffect(controller, current, active, approval, tool) {
        val run = current.withPendingApproval(approval && active == current.id)
        controller.observe(run, tool && active == current.id)
    }
}
