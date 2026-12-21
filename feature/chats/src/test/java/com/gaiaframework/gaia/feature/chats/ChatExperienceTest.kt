package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ExperienceSample
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExperienceTest {
    @Test
    fun visibleStagesAreRunBoundBatchedAndDeduplicated() =
        runTest {
            var now = 2L
            val posts = mutableListOf<List<ExperienceSample>>()
            val metrics = ChatExperience(this, 1.0, { now }) { posts.add(it) }
            metrics.visible = true
            val admitted = metrics.beginTurn()
            now = 22
            admitted("run")
            metrics.displayed("stale", "first_text")
            metrics.displayed("run", "first_activity")
            now += 40
            metrics.displayed("run", "first_text")
            metrics.displayed("run", "first_text")
            metrics.approvalReceived("approval")
            now += 5
            metrics.approvalDisplayed("stale")
            metrics.approvalDisplayed("approval")
            metrics.approvalDisplayed("approval")
            metrics.approving("run")
            metrics.resumed("run", "approval.resolved")
            metrics.resumed("stale", "message.delta")
            now += 75
            metrics.resumed("run", "run.resumed")
            metrics.resumed("run", "message.delta")
            val settled = metrics.recover("run", "run", null)
            now += 15
            settled?.invoke()
            metrics.displayed("run", "final_render")
            metrics.voicePlayback(34)
            assertTrue(posts.isEmpty())
            testScheduler.advanceUntilIdle()
            assertEquals(
                listOf(
                    ExperienceSample("first_activity", 20),
                    ExperienceSample("first_text", 60),
                    ExperienceSample("approval_visible", 5),
                    ExperienceSample("approval_resume", 75),
                    ExperienceSample("caught_up", 15),
                    ExperienceSample("final_render", 155),
                    ExperienceSample("voice_playback", 34),
                ),
                posts.single(),
            )
        }

    @Test
    fun replayedApprovalsKeepFirstReceiptAndCannotReportTwice() =
        runTest {
            var now = 100L
            val samples = mutableListOf<ExperienceSample>()
            val metrics = ChatExperience(this, 1.0, { now }) { samples.addAll(it) }
            metrics.visible = true

            metrics.approvalReceived("a")
            now += 5
            metrics.approvalReceived("a")
            now += 9
            metrics.approvalDisplayed("a")
            metrics.approvalReceived("a")
            metrics.approvalDisplayed("a")

            metrics.approvalReceived("b")
            now += 4
            metrics.approvalReceived("a")
            metrics.approvalDisplayed("b")
            testScheduler.advanceUntilIdle()

            assertEquals(
                listOf(ExperienceSample("approval_visible", 14), ExperienceSample("approval_visible", 4)),
                samples,
            )
        }

    @Test
    fun backgroundDisabledAndOutOfBoundsMeasurementsAreDiscarded() =
        runTest {
            val posts = mutableListOf<List<ExperienceSample>>()
            val metrics = ChatExperience(this, 1.0) { posts.add(it) }
            metrics.visible = true
            val admitted = metrics.beginTurn()
            metrics.approvalReceived("approval")
            val recovery = metrics.recover("run", "run", null)
            metrics.visible = false
            metrics.visible = true
            admitted("run")
            recovery?.invoke()
            metrics.approvalReceived("approval")
            metrics.approvalDisplayed("approval")
            metrics.displayed("run", "first_text")
            metrics.voicePlayback(-1)
            metrics.voicePlayback(3600001)
            val disabled = ChatExperience(this, 0.0) { posts.add(it) }
            disabled.visible = true
            disabled.beginTurn()("run")
            disabled.displayed("run", "final_render")
            disabled.voicePlayback(10)
            testScheduler.advanceUntilIdle()
            assertTrue(posts.isEmpty())
        }

    @Test
    fun batchesAreBoundedAndFailuresDoNotRetryOrFailChat() =
        runTest {
            val sizes = mutableListOf<Int>()
            val metrics =
                ChatExperience(this, 1.0) {
                    sizes.add(it.size)
                    error("unreachable")
                }
            repeat(40) { metrics.voicePlayback(it.toLong()) }
            testScheduler.advanceUntilIdle()
            metrics.voicePlayback(100)
            testScheduler.advanceUntilIdle()
            assertEquals(listOf(24, 1), sizes)
        }
}
