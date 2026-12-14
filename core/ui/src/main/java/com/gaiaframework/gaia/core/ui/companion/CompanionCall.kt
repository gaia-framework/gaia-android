package com.gaiaframework.gaia.core.ui.companion

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.model.CompanionPreferences
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlin.math.roundToInt

@Composable
fun VoiceCompanion(
    session: VoiceSessionState,
    review: VoiceReviewState? = null,
    compact: Boolean = false,
) {
    val controller = LocalCompanion.current ?: return
    val prefs = controller.preferences ?: return
    if (!session.call) return
    DisposableEffect(controller) {
        controller.callPanels++
        onDispose { controller.callPanels-- }
    }
    if (!prefs.enabled) {
        LaunchedEffect(controller) { controller.showCall(false) }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (controller.visibleCall) {
            val current = review?.tasks?.firstOrNull { it.pendingApproval != null } ?: review?.tasks?.lastOrNull()
            CallAvatar(controller, session, prefs, if (compact) 58.dp else 104.dp, current?.run)
        }
        FilterChip(
            selected = controller.visibleCall,
            onClick = { controller.showCall(!controller.visibleCall) },
            label = { Text("AI Companion") },
            leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp)) },
        )
    }
}

/**
 * Each activation retains identifiers only. Revisions and saved copies of
 * earlier input stay excluded across full and minimized presentations.
 */
internal class VoiceActivation(
    session: VoiceSessionState = VoiceSessionState(),
) {
    private val existing = session.captions.mapTo(mutableSetOf()) { it.id }
    private val messages =
        session.typedInputs.mapTo(mutableSetOf()) { it.messageId }.apply {
            session.captions.filter { it.messageId.isNotBlank() }.forEach { add(it.messageId) }
        }

    fun allows(line: VoiceCaption) = line.id !in existing && line.messageId !in messages
}

internal fun VoiceSessionState.dialogue(activation: VoiceActivation = VoiceActivation()): List<VoiceCaption> {
    val lines = captions.filter { it.speaker in listOf("user", "assistant") && it.text.isNotBlank() }.toMutableList()
    val typed = typedInputs.lastOrNull { it.text.isNotBlank() }
    if (typed != null && lines.none { it.messageId == typed.messageId }) {
        val position = lines.indexOfLast { it.id == typed.afterCaptionId } + 1
        if (position > 0 || typed.afterCaptionId == null) {
            lines.add(position, VoiceCaption(typed.messageId, typed.messageId, "user", typed.text, 0, 0, 0))
        }
    }
    val eligible = lines.filter(activation::allows)
    return eligible.take(eligible.indexOfLast { it.speaker == "user" } + 1).takeLast(4)
}

internal fun VoiceSessionState.livePose(working: Boolean): Performance {
    val speaking = !outputMuted && outputLevel > 0.015f
    val level =
        if (speaking) {
            outputLevel
        } else if (muted) {
            0f
        } else {
            inputLevel
        }
    val phase =
        when {
            connection != VoiceConnectionState.ACTIVE -> "idle"
            speaking -> "speaking"
            working || pendingText -> "busy"
            else -> "attend"
        }
    return Performance(phase, quantized(level))
}

private fun quantized(level: Float) = if (level.isFinite()) (level.coerceIn(0f, 1f) * 24).roundToInt() / 24f else 0f

internal fun Run?.voiceActivity() =
    when {
        this == null -> null
        finished -> status.name.lowercase()
        approval -> "approval"
        else -> "working"
    }

private val VoiceSessionState.available get() = live && connection == VoiceConnectionState.ACTIVE

@Composable
internal fun CallAvatar(
    controller: CompanionController,
    session: VoiceSessionState,
    prefs: CompanionPreferences,
    size: Dp,
    task: Run? = null,
) {
    val activation = controller.activation
    val lines = remember(session.captions, session.typedInputs, activation) { session.dialogue(activation) }
    val user = lines.lastOrNull()
    val sid = session.sessionId
    // taskRunIds includes completed work. Only the reviewed run can tell us
    // whether it is still active, especially in the compact view.
    val taskId = task?.id
    val activity = task.voiceActivity()
    var ready by remember { mutableStateOf(false) }
    val playbackAtTurnStart = remember(sid, activation, user?.id) { session.playbackInterruptions }
    var cue by remember(sid, prefs, activation) { mutableStateOf(Performance()) }
    var interruptions by remember(sid) { mutableIntStateOf(0) }
    val director = controller.voiceDirector
    LaunchedEffect(sid, user?.id, session.playbackInterruptions) {
        if (user != null || session.playbackInterruptions > 0) interruptions++
        cue = cue.copy(direction = null)
    }
    // A caption can be revised even after speech ends. Keep the request alive
    // for the same turn, but cancel immediately on interruption or a new turn.
    val latest by rememberUpdatedState(if (session.playbackInterruptions == playbackAtTurnStart) lines else emptyList())
    LaunchedEffect(sid, user?.id, activation, session.playbackInterruptions, taskId, activity, ready, prefs, session.connection) {
        if (!ready || prefs.still) return@LaunchedEffect
        if (!session.available || sid.isNullOrBlank()) {
            return@LaunchedEffect
        }
        val taskEvent = activity?.let { MotionEvent("$sid/$taskId/$it", sid, sid, voice = true, activity = it) }
        director.perform(sid, { latest }, taskEvent, prefs) {
            cue = Performance(direction = it, cueId = cue.cueId + 1)
        }
    }
    val pose = session.livePose(activity == "working")
    CompanionAvatar(prefs, pose.copy(interrupt = interruptions, direction = cue.direction, cueId = cue.cueId), Modifier.size(size)) {
        ready = it
    }
}

internal suspend fun CompanionDirector.perform(
    sid: String,
    dialogue: () -> List<VoiceCaption>,
    taskEvent: MotionEvent?,
    prefs: CompanionPreferences,
    show: (JsonObject) -> Unit,
) {
    val user = dialogue().lastOrNull()
    val key = "$sid/user/${user?.id}"
    if (user != null && !used(key)) {
        var lines = dialogue()
        do {
            val text = lines.lastOrNull()?.text
            delay(480)
            lines = dialogue()
            val latest = lines.lastOrNull() ?: return
            if (latest.id != user.id) return
        } while (latest.text != text)
        direct(MotionEvent(key, sid, sid, voice = true, lines = lines), prefs)?.let(show)
    }
    if (taskEvent != null) {
        delay(1200)
        direct(taskEvent, prefs)?.let(show)
    }
}
