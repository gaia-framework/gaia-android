package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ExperienceCoverage
import com.gaiaframework.gaia.core.model.ExperienceSample
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExperienceCoverageTest {
    @Test
    fun aLateRenderFollowsAStartsOnlyFlushAndCannotDoubleCount() =
        runTest {
            val posts = mutableListOf<Pair<List<ExperienceSample>, List<ExperienceCoverage>>>()
            var now = 0L
            val metrics = ChatExperience(this, 1.0, { now }, true) { samples, coverage -> posts.add(samples to coverage) }
            metrics.visible = true
            metrics.beginTurn()("run")
            metrics.displayed("run", "unknown")
            testScheduler.advanceUntilIdle()
            assertTrue(posts.single().first.isEmpty())
            assertEquals(
                listOf("first_activity", "first_text", "final_render").map { ExperienceCoverage(it, "started", 1) },
                posts.single().second,
            )
            now += 2000
            metrics.displayed("run", "first_activity")
            metrics.displayed("run", "first_activity")
            testScheduler.advanceUntilIdle()
            assertEquals(listOf(ExperienceSample("first_activity", 2000)), posts[1].first)
            assertTrue(posts[1].second.isEmpty())

            metrics.displayed("run", "final_render")
            metrics.visible = false
            testScheduler.advanceUntilIdle()
            assertEquals(listOf(ExperienceCoverage("first_text", "discarded", 1)), posts[2].second)
            assertEquals(listOf(ExperienceSample("final_render", 2000)), posts[2].first)
        }

    @Test
    fun abandonedHiddenAndFailedStagesSettleWithoutIdentifiers() =
        runTest {
            val counts = mutableListOf<ExperienceCoverage>()
            val metrics =
                ChatExperience(this, 1.0, coverageEnabled = true) { samples, coverage ->
                    assertTrue(samples.isEmpty())
                    counts.addAll(coverage)
                }
            metrics.visible = true
            metrics.beginTurn()(null)
            metrics.beginTurn()("run")
            metrics.approvalReceived("run", "a")
            metrics.approvalReceived("run", "a")
            metrics.approving("run", "a")
            metrics.recover("run", "run", null)?.close()
            metrics.resumed("run", "run.failed")
            metrics.visible = false
            metrics.approvalDisplayed("a")
            metrics.displayed("run", "first_activity")
            testScheduler.advanceUntilIdle()

            val expected =
                mapOf(
                    "first_activity" to 2,
                    "first_text" to 2,
                    "final_render" to 2,
                    "approval_visible" to 1,
                    "approval_resume" to 1,
                    "caught_up" to 1,
                )
            assertEquals(expected.size * 2, counts.size)
            for (outcome in listOf("started", "discarded")) {
                assertEquals(expected, counts.filter { it.outcome == outcome }.associate { it.stage to it.count })
            }
        }

    @Test
    fun fullBufferAndInvalidDurationHaveSeparateOutcomes() =
        runTest {
            val counts = mutableListOf<ExperienceCoverage>()
            val metrics =
                ChatExperience(this, 1.0, coverageEnabled = true) { samples, coverage ->
                    assertEquals(24, samples.size)
                    counts.addAll(coverage)
                }
            repeat(40) { metrics.beginPlayback()(it.toLong()) }
            metrics.beginPlayback()(-1)
            testScheduler.advanceUntilIdle()
            assertEquals(
                listOf(
                    ExperienceCoverage("voice_playback", "started", 41),
                    ExperienceCoverage("voice_playback", "dropped", 16),
                    ExperienceCoverage("voice_playback", "discarded", 1),
                ),
                counts,
            )
        }

    @Test
    fun queuedPlaybackWithoutEvidenceIsDiscardedAndACompletedSampleIsNotRepeated() =
        runTest {
            val counts = mutableListOf<ExperienceCoverage>()
            val samples = mutableListOf<ExperienceSample>()
            val metrics =
                ChatExperience(this, 1.0, coverageEnabled = true) { values, coverage ->
                    samples.addAll(values)
                    counts.addAll(coverage)
                }
            val idle = VoiceSessionState()
            val observed = PlaybackExperience(idle, metrics)
            val active = VoiceSessionState(VoiceConnectionState.ACTIVE, sessionId = "a")
            observed.update(active)
            observed.update(idle)
            observed.update(active.copy(firstPcmQueued = true))
            observed.update(idle)
            val second = active.copy(sessionId = "b", firstPcmPlayoutMs = 28)
            observed.update(second)
            observed.update(second)
            observed.update(idle)
            testScheduler.advanceUntilIdle()

            assertEquals(listOf(ExperienceSample("voice_playback", 28)), samples)
            assertEquals(
                listOf(ExperienceCoverage("voice_playback", "started", 2), ExperienceCoverage("voice_playback", "discarded", 1)),
                counts,
            )
        }

    @Test
    fun legacyAndExcludedSamplingCannotReportCounters() =
        runTest {
            val posts = mutableListOf<List<ExperienceCoverage>>()
            val legacy = ChatExperience(this, 1.0) { _, coverage -> posts.add(coverage) }
            val disabled = ChatExperience(this, 0.0, coverageEnabled = true) { _, coverage -> posts.add(coverage) }
            for (metrics in listOf(legacy, disabled)) {
                metrics.visible = true
                metrics.beginTurn()("run")
                metrics.beginPlayback()(1)
                metrics.visible = false
            }
            testScheduler.advanceUntilIdle()
            assertTrue(posts.single().isEmpty())
        }
}
