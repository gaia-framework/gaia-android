package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ExperienceCoverage
import com.gaiaframework.gaia.core.model.ExperienceSample
import com.gaiaframework.gaia.core.model.RunExecutionPause
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import kotlinx.coroutines.CoroutineScope
import kotlin.random.Random

/** Main-thread, monotonic timing. Run and approval IDs stay on this device to correlate callbacks. */
internal class ChatExperience(
    scope: CoroutineScope,
    private val rate: Double,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    coverageEnabled: Boolean = false,
    send: suspend (List<ExperienceSample>, List<ExperienceCoverage>) -> Unit,
) {
    private val buffer = ExperienceBuffer(scope, coverageEnabled, send)
    private val seenApprovals = linkedSetOf<String>()
    private var turn: Turn? = null
    private var approval: Decision? = null
    private var resuming: Decision? = null
    private var recovery: ExperienceMarker? = null

    private class Decision(
        val runId: String,
        val approvalId: String,
        val marker: ExperienceMarker,
    )

    private class Turn(
        val marker: ExperienceMarker,
        var runId: String? = null,
    )

    var visible = false
        set(value) {
            if (!value && field) reset()
            field = value
        }

    private fun start(vararg stages: String): ExperienceMarker? =
        if (visible && Random.nextDouble() < rate) ExperienceMarker(buffer, now, *stages) else null

    fun beginTurn(): (String?) -> Unit {
        turn?.marker?.close()
        val pending = start("first_activity", "first_text", "final_render")?.let { Turn(it) }
        turn = pending
        return { id ->
            if (pending != null && pending === turn && pending.runId == null) {
                if (id == null) pending.marker.close() else pending.runId = id
            }
        }
    }

    fun recover(
        runId: String,
        active: String?,
        lookup: PendingRunLookup?,
    ): ExperienceMarker? {
        recovery?.close()
        recovery = if (runId == active && lookup == null) start("caught_up") else null
        return recovery
    }

    fun reset() {
        turn?.marker?.close()
        turn = null
        approval?.marker?.close()
        approval = null
        resuming?.marker?.close()
        resuming = null
        recovery?.close()
        recovery = null
    }

    fun displayed(
        id: String,
        stage: String,
    ) {
        val current = turn?.takeIf { it.runId == id } ?: return
        current.marker.finish(stage)
        if (stage == "final_render") current.marker.close()
    }

    fun approvalReceived(
        runId: String,
        approvalId: String?,
    ) {
        // Recovery and live events can deliver the same challenge before or after its first render.
        if (approvalId.isNullOrBlank() || !seenApprovals.add(approvalId)) return
        if (seenApprovals.size > 128) seenApprovals.remove(seenApprovals.first())
        // Measure the transition to the next challenge before the user starts deliberating again.
        if (approvalId != resuming?.approvalId) finishResume(runId)
        approval?.marker?.close()
        approval = start("approval_visible")?.let { Decision(runId, approvalId, it) }
    }

    fun approvalDisplayed(approvalId: String) {
        val received = approval?.takeIf { it.approvalId == approvalId } ?: return
        approval = null
        received.marker.finish("approval_visible")
    }

    fun approving(
        runId: String,
        approvalId: String,
    ) {
        approval?.marker?.close()
        resuming?.marker?.close()
        resuming = start("approval_resume")?.let { Decision(runId, approvalId, it) }
    }

    fun recovered(snapshot: RunRecovery) {
        val run = snapshot.run
        val challenge = snapshot.pendingApproval
        when {
            run.status == RunStatus.FAILED || run.status == RunStatus.CANCELLED -> abandon(run.id)
            challenge != null -> approvalReceived(run.id, challenge.approvalRequestId)
            run.status == RunStatus.COMPLETED || snapshot.confirmedRunning() -> finishResume(run.id)
        }
    }

    private fun RunRecovery.confirmedRunning(): Boolean {
        val detail = statusDetail ?: run.statusDetail
        if (detail == "waiting_for_approval" || detail == "cancelling") return false
        return run.status == RunStatus.RUNNING && RunExecutionPause.from(run.status, detail) == null
    }

    private fun abandon(runId: String) {
        if (turn?.runId == runId) turn?.marker?.close()
        if (approval?.runId == runId) approval?.marker?.close()
        if (resuming?.runId == runId) resuming?.marker?.close()
    }

    fun resumed(
        runId: String,
        event: String,
    ) {
        when (event) {
            "run.resumed", "run.completed", "tool_call" -> finishResume(runId)
            "run.failed", "run.cancelled", "error" -> abandon(runId)
            else -> if (event.startsWith("message.")) finishResume(runId)
        }
    }

    private fun finishResume(runId: String) {
        val pending = resuming?.takeIf { it.runId == runId } ?: return
        resuming = null
        pending.marker.finish("approval_resume")
    }

    fun beginPlayback(): (Long?) -> Unit {
        val sampled = Random.nextDouble() < rate
        if (sampled) buffer.started("voice_playback")
        return { elapsed ->
            if (sampled) {
                if (elapsed == null) buffer.discarded("voice_playback") else buffer.complete("voice_playback", elapsed)
            }
        }
    }
}
