package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ExperienceCoverage
import com.gaiaframework.gaia.core.model.ExperienceSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** A bounded queue and at most one counter for each of seven stages and three outcomes. */
internal class ExperienceBuffer(
    private val scope: CoroutineScope,
    private val coverageEnabled: Boolean,
    private val send: suspend (List<ExperienceSample>, List<ExperienceCoverage>) -> Unit,
) {
    private val samples = mutableListOf<ExperienceSample>()
    private val counts = mutableMapOf<Pair<String, String>, Int>()
    private var sending: Job? = null

    fun started(stage: String) = count(stage, "started")

    fun discarded(stage: String) = count(stage, "discarded")

    fun complete(
        stage: String,
        elapsed: Long,
    ) {
        when {
            elapsed !in 0L..3_600_000L -> discarded(stage)
            samples.size >= 24 -> count(stage, "dropped")
            else -> {
                samples.add(ExperienceSample(stage, elapsed))
                schedule()
            }
        }
    }

    private fun count(
        stage: String,
        outcome: String,
    ) {
        if (!coverageEnabled) return
        val key = stage to outcome
        counts[key] = (counts.getOrDefault(key, 0) + 1).coerceAtMost(1_000_000)
        schedule()
    }

    private fun schedule() {
        if (sending?.isActive == true) return
        sending =
            scope.launch {
                while (samples.isNotEmpty() || counts.isNotEmpty()) {
                    delay(1500)
                    val timings = samples.toList()
                    val coverage = counts.map { (key, value) -> ExperienceCoverage(key.first, key.second, value) }
                    samples.clear()
                    counts.clear()
                    // No persistence, retries, or user-visible errors for optional telemetry.
                    runCatching { send(timings, coverage) }
                    currentCoroutineContext().ensureActive()
                }
            }
    }
}

/** Each sampled stage ends exactly once, even if a late callback races navigation or recovery. */
internal class ExperienceMarker(
    private val buffer: ExperienceBuffer,
    private val now: () -> Long,
    vararg stages: String,
) : AutoCloseable {
    private val start = now()
    private val pending = stages.toMutableSet().onEach(buffer::started)

    fun finish(stage: String) {
        if (pending.remove(stage)) buffer.complete(stage, now() - start)
    }

    override fun close() {
        pending.forEach(buffer::discarded)
        pending.clear()
    }
}
