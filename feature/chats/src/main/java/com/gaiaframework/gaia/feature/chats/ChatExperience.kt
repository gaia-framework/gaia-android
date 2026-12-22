package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ExperienceSample
import com.gaiaframework.gaia.core.model.RunExecutionPause
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Main-thread, monotonic timing. Run and approval IDs stay on this device to correlate callbacks. */
internal class ChatExperience(
    private val scope: CoroutineScope,
    private val rate: Double,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val send: suspend (List<ExperienceSample>) -> Unit,
) {
    private val batch = mutableListOf<ExperienceSample>()
    private var sending: Job? = null
    private var turn: Turn? = null
    private val seenApprovals = linkedSetOf<String>()
    private var approval: Pair<String, Long>? = null
    private var resuming: Resume? = null

    private class Resume(
        val runId: String,
        val approvalId: String,
        val start: Long,
    )

    private class Turn(
        val runId: String,
        val start: Long,
    ) {
        val seen = mutableSetOf<String>()
    }

    private var generation = 0L
    var visible = false
        set(value) {
            if (!value && field) hidden()
            field = value
        }

    private fun start(): Long? = now().takeIf { visible && Random.nextDouble() < rate }

    fun beginTurn(): (String) -> Unit {
        val start = start()
        val epoch = generation
        return { id -> if (generation == epoch) admitted(id, start) }
    }

    fun recover(
        runId: String,
        active: String?,
        lookup: PendingRunLookup?,
    ): (() -> Unit)? {
        if (runId != active || lookup != null) return null
        val start = start() ?: return null
        val epoch = generation
        return { if (generation == epoch) measure("caught_up", start) }
    }

    private fun admitted(
        id: String,
        start: Long?,
    ) {
        turn = start?.let { Turn(id, it) }
    }

    private fun hidden() {
        generation++
        turn = null
        approval = null
        resuming = null
    }

    fun displayed(
        id: String,
        stage: String,
    ) {
        val current = turn ?: return
        if (id == current.runId && current.seen.add(stage)) measure(stage, current.start)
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
        approval = start()?.let { approvalId to it }
    }

    fun approvalDisplayed(approvalId: String) {
        val received = approval?.takeIf { it.first == approvalId } ?: return
        approval = null
        measure("approval_visible", received.second)
    }

    fun approving(
        runId: String,
        approvalId: String,
    ) {
        resuming = start()?.let { Resume(runId, approvalId, it) }
    }

    fun recovered(snapshot: RunRecovery) {
        val run = snapshot.run
        val challenge = snapshot.pendingApproval
        when {
            run.status == RunStatus.FAILED || run.status == RunStatus.CANCELLED -> abandonResume(run.id)
            challenge != null -> approvalReceived(run.id, challenge.approvalRequestId)
            run.status == RunStatus.COMPLETED || snapshot.confirmedRunning() -> finishResume(run.id)
        }
    }

    private fun RunRecovery.confirmedRunning(): Boolean {
        val detail = statusDetail ?: run.statusDetail
        if (detail == "waiting_for_approval" || detail == "cancelling") return false
        return run.status == RunStatus.RUNNING && RunExecutionPause.from(run.status, detail) == null
    }

    private fun abandonResume(runId: String) {
        if (resuming?.runId == runId) resuming = null
    }

    fun resumed(
        runId: String,
        event: String,
    ) {
        if (resuming == null) return
        when (event) {
            "run.resumed", "run.completed", "tool_call" -> finishResume(runId)
            "run.failed", "run.cancelled", "error" -> abandonResume(runId)
            else -> if (event.startsWith("message.")) finishResume(runId)
        }
    }

    private fun finishResume(runId: String) {
        val pending = resuming?.takeIf { it.runId == runId } ?: return
        resuming = null
        measure("approval_resume", pending.start)
    }

    fun voicePlayback(elapsed: Long) {
        if (Random.nextDouble() < rate) enqueue("voice_playback", elapsed)
    }

    private fun measure(
        stage: String,
        start: Long,
    ) = enqueue(stage, now() - start)

    private fun enqueue(
        stage: String,
        elapsed: Long,
    ) {
        if (elapsed !in 0L..3_600_000L || batch.size >= 24) return
        batch.add(ExperienceSample(stage, elapsed))
        if (sending?.isActive == true) return
        sending =
            scope.launch {
                while (batch.isNotEmpty()) {
                    delay(1500)
                    val samples = batch.toList()
                    batch.clear()
                    // No retries, persistence or user-visible error if optional telemetry fails.
                    runCatching { send(samples) }
                    currentCoroutineContext().ensureActive()
                }
            }
    }
}
