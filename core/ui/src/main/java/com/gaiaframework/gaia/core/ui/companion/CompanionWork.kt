package com.gaiaframework.gaia.core.ui.companion

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.CompanionPreferences
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus
import kotlinx.coroutines.delay

@Composable
fun activeCompanionRun(conversationId: String?): Run? {
    val controller = LocalCompanion.current ?: return null
    val visible = conversationId != null && conversationId in controller.conversations
    if (!controller.textEnabled || controller.visibleCall || !visible) return null
    val work = controller.tasks.firstOrNull { it.run.conversationId == conversationId } ?: return null
    return work.run.takeIf { work.ended == null || (it.status == RunStatus.COMPLETED && controller.now - work.ended < 1800) }
}

@Composable
fun CompanionRunStatus(
    run: Run,
    label: String,
    duration: String?,
    modifier: Modifier = Modifier,
) {
    val controller = LocalCompanion.current ?: return
    val prefs = controller.preferences ?: return
    val work = controller.tasks.firstOrNull { it.run.id == run.id && it.run.conversationId == run.conversationId } ?: return
    val title = work.statusLabel(run, label)
    Surface(
        modifier = modifier.padding(vertical = 4.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            Modifier.padding(start = 6.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorkAvatar(controller, work, prefs)
            Column {
                Text(title, style = MaterialTheme.typography.labelLarge)
                if (duration != null) {
                    Text(duration, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

internal fun Work.statusLabel(
    run: Run,
    label: String,
): String =
    when {
        run.approval -> "Waiting for approval"
        tool && run.status == RunStatus.RUNNING && label == "Running" -> "Using a tool"
        run.status == RunStatus.RUNNING && run.statusDetail == null && label == "Running" -> "Working on your request"
        else -> label
    }

internal val Work.stopped: Boolean
    get() = run.finished || run.statusDetail == "cancelling" || (run.needsInput && !run.approval)

internal fun Work.matches(candidate: Work): Boolean =
    run.id == candidate.run.id &&
        run.conversationId == candidate.run.conversationId &&
        consent == candidate.consent &&
        !stopped &&
        activity() == candidate.activity()

internal fun Work.activity() =
    when {
        stopped -> null
        run.approval -> "approval"
        tool && run.status == RunStatus.RUNNING && run.statusDetail == null -> "tool"
        else -> null
    }

@Composable
private fun WorkAvatar(
    controller: CompanionController,
    work: Work,
    prefs: CompanionPreferences,
) {
    val run = work.run
    var ready by remember { mutableStateOf(false) }
    var cue by remember(run.id, prefs) { mutableStateOf(Performance()) }
    val activity = work.activity()
    val stop = work.stopped
    LaunchedEffect(ready, run.id, stop, activity, prefs) {
        if (ready && !stop && work.consent != null) {
            controller.schedule(work, prefs, activity) {
                cue = Performance(direction = it, cueId = cue.cueId + 1)
            }
        }
    }
    val phase =
        when {
            run.needsInput -> "attend"
            stop -> "idle"
            else -> "busy"
        }
    val pose = if (stop && !run.finished) Performance() else cue
    CompanionAvatar(prefs, pose.copy(phase = phase, completed = run.status == RunStatus.COMPLETED), Modifier.size(60.dp)) { ready = it }
}

internal suspend fun CompanionController.schedule(
    work: Work,
    prefs: CompanionPreferences,
    activity: String?,
    show: (kotlinx.serialization.json.JsonObject) -> Unit,
) {
    if (!canDirect(work, prefs)) return
    val run = work.run
    val steps = work.steps(activity)
    for (step in steps) {
        val key = "${run.id}/$step"
        if (chatDirector.used(key)) continue
        val after =
            when (step) {
                "dialogue" -> work.started + 650
                "approval" -> System.currentTimeMillis() + 450
                else -> System.currentTimeMillis() + 1400
            }
        delay(maxOf(after, lastDecision + 2400) - System.currentTimeMillis())
        if (!canDirect(work, prefs)) return
        lastDecision = System.currentTimeMillis()
        val event = MotionEvent(key, run.id, run.conversationId, activity = step.takeUnless { it == "dialogue" })
        chatDirector.direct(event, prefs)?.takeIf { canDirect(work, prefs) }?.let(show)
    }
}

private fun Work.steps(activity: String?) =
    buildList {
        if (System.currentTimeMillis() - started < 9500 && !run.approval) add("dialogue")
        if (activity != null) add(activity)
    }
