package com.gaiaframework.gaia.core.ui.companion

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.model.BackgroundCompanion
import com.gaiaframework.gaia.core.model.CompanionPreferences
import com.gaiaframework.gaia.core.model.RunExecutionPause
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceSessionState

@Composable
fun CompanionOverlay(
    openChat: (String) -> Unit,
    openVoice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val controller = LocalCompanion.current ?: return
    val prefs = controller.preferences ?: return
    if (controller.callPanels > 0) return
    val placement = modifier.padding(horizontal = 14.dp, vertical = 12.dp).widthIn(max = 310.dp)
    if (controller.visibleCall) {
        CallOverlay(controller, prefs, placement.imePadding(), openChat, openVoice)
    } else {
        TaskOverlay(controller, prefs, placement, openChat)
    }
}

@Composable
private fun TaskOverlay(
    controller: CompanionController,
    prefs: CompanionPreferences,
    placement: Modifier,
    openChat: (String) -> Unit,
) {
    if (!prefs.enabled || prefs.background == BackgroundCompanion.Off) return
    if (WindowInsets.ime.getBottom(LocalDensity.current) > 0) return
    val work = controller.backgroundWork(prefs) ?: return
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, work.run.id, work.ended) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { controller.displayed(work) }
    }
    BackgroundTask(work, prefs, placement, { openChat(work.run.conversationId) }, { controller.dismiss(work) })
}

internal fun CompanionController.backgroundWork(prefs: CompanionPreferences) =
    tasks.filter { it.run.conversationId !in conversations && it.background(prefs.background, now) }.maxByOrNull { it.priority }

@Composable
private fun CallOverlay(
    controller: CompanionController,
    prefs: CompanionPreferences,
    placement: Modifier,
    openChat: (String) -> Unit,
    openVoice: () -> Unit,
) {
    val session by controller.voice.state.collectAsStateWithLifecycle()
    if (session.call) {
        CompactCall(controller, session, prefs, placement) {
            val conversation = session.inlineOwner(controller.inlineOwner)
            if (conversation != null) openChat(conversation) else openVoice()
        }
    }
}

@Composable
internal fun CompactCall(
    controller: CompanionController,
    session: VoiceSessionState,
    prefs: CompanionPreferences,
    modifier: Modifier,
    restore: () -> Unit,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        shadowElevation = 8.dp,
    ) {
        Row(
            Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (prefs.enabled) CallAvatar(controller, session, prefs, 74.dp)
            Column {
                TextButton(onClick = restore) {
                    val seconds = session.durationSeconds
                    Text("Voice call  ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}")
                    Icon(Icons.Rounded.OpenInFull, "Return to call", Modifier.padding(start = 8.dp).size(16.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = { controller.voice.setMuted(!session.muted) }) {
                        if (session.muted) Icon(Icons.Rounded.MicOff, "Unmute microphone") else Icon(Icons.Rounded.Mic, "Mute microphone")
                    }
                    if (session.live) {
                        IconButton(onClick = { controller.voice.setOutputMuted(!session.outputMuted) }) {
                            if (session.outputMuted) {
                                Icon(Icons.AutoMirrored.Rounded.VolumeOff, "Enable call audio")
                            } else {
                                Icon(Icons.AutoMirrored.Rounded.VolumeUp, "Silence call audio")
                            }
                        }
                    }
                    FilledIconButton(
                        onClick = controller.voice::stop,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) { Icon(Icons.Rounded.CallEnd, "End call", tint = MaterialTheme.colorScheme.onError) }
                }
            }
        }
    }
}

private fun taskTitle(work: Work): String {
    val pause = RunExecutionPause.from(work.run.status, work.run.statusDetail)
    return when {
        work.run.status == RunStatus.COMPLETED -> "Response ready"
        work.run.status == RunStatus.CANCELLED -> "Task cancelled"
        work.run.status == RunStatus.FAILED -> "Task failed"
        work.run.approval -> "Waiting for approval"
        pause != null -> pause.label
        work.run.statusDetail == "waiting_for_voice_context" -> "Your reply is needed"
        work.run.statusDetail == "cancelling" -> "Cancelling"
        else -> "Working on your request"
    }
}

@Composable
internal fun BackgroundTask(
    work: Work,
    prefs: CompanionPreferences,
    modifier: Modifier,
    open: () -> Unit,
    dismiss: () -> Unit,
) {
    Surface(
        onClick = open,
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        shadowElevation = 8.dp,
    ) {
        Row(
            Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val phase =
                if (work.run.needsInput) {
                    "attend"
                } else if (work.run.finished) {
                    "idle"
                } else {
                    "busy"
                }
            val pose = Performance(phase, completed = work.run.status == RunStatus.COMPLETED)
            CompanionAvatar(prefs, pose, Modifier.size(62.dp))
            Column(Modifier.weight(1f)) {
                Text(taskTitle(work), style = MaterialTheme.typography.labelLarge)
                Text("Open chat", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = dismiss) { Icon(Icons.Rounded.Close, "Dismiss task update") }
        }
    }
}
