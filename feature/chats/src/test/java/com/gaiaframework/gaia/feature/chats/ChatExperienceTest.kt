package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.ExperienceSample
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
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
            val metrics = ChatExperience(this, 1.0, { now }) { values, _ -> posts.add(values) }
            metrics.visible = true
            val admitted = metrics.beginTurn()
            now = 22
            admitted("run")
            metrics.displayed("stale", "first_text")
            metrics.displayed("run", "first_activity")
            now += 40
            metrics.displayed("run", "first_text")
            metrics.displayed("run", "first_text")
            metrics.approvalReceived("run", "approval")
            now += 5
            metrics.approvalDisplayed("stale")
            metrics.approvalDisplayed("approval")
            metrics.approvalDisplayed("approval")
            metrics.approving("run", "approval")
            metrics.resumed("run", "approval.resolved")
            metrics.resumed("stale", "message.delta")
            now += 75
            metrics.resumed("run", "run.resumed")
            metrics.resumed("run", "message.delta")
            val settled = metrics.recover("run", "run", null)
            now += 15
            settled?.finish("caught_up")
            metrics.displayed("run", "final_render")
            metrics.beginPlayback()(34)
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
            val metrics = ChatExperience(this, 1.0, { now }) { values, _ -> samples.addAll(values) }
            metrics.visible = true

            metrics.approvalReceived("run", "a")
            now += 5
            metrics.approvalReceived("run", "a")
            now += 9
            metrics.approvalDisplayed("a")
            metrics.approvalReceived("run", "a")
            metrics.approvalDisplayed("a")

            metrics.approvalReceived("run", "b")
            now += 4
            metrics.approvalReceived("run", "a")
            metrics.approvalDisplayed("b")
            testScheduler.advanceUntilIdle()

            assertEquals(
                listOf(ExperienceSample("approval_visible", 14), ExperienceSample("approval_visible", 4)),
                samples,
            )
        }

    @Test
    fun resumeTimingExcludesTheNextDecisionAndIgnoresReplayedChallenges() =
        runTest {
            var now = 100L
            val samples = mutableListOf<ExperienceSample>()
            val metrics = ChatExperience(this, 1.0, { now }) { values, _ -> samples.addAll(values) }
            metrics.visible = true
            metrics.approving("run", "a")
            now += 5
            metrics.recovered(snapshot(RunStatus.WAITING_FOR_APPROVAL, "a"))
            metrics.approvalReceived("run", "a")
            now += 6
            metrics.approvalReceived("run", "b")
            now += 30_000
            metrics.resumed("run", "message.delta")

            metrics.approving("run", "b")
            now += 2
            metrics.recovered(snapshot(RunStatus.WAITING_FOR_APPROVAL, "a"))
            metrics.recovered(snapshot(RunStatus.WAITING_FOR_APPROVAL, "b"))
            now += 7
            metrics.recovered(snapshot(RunStatus.WAITING_FOR_APPROVAL, "c"))
            testScheduler.advanceUntilIdle()
            assertEquals(
                listOf(ExperienceSample("approval_resume", 11), ExperienceSample("approval_resume", 9)),
                samples,
            )
        }

    @Test
    fun authoritativeRecoveryCanFinishResumeWithoutAnotherEvent() =
        runTest {
            var now = 100L
            val samples = mutableListOf<ExperienceSample>()
            val metrics = ChatExperience(this, 1.0, { now }) { values, _ -> samples.addAll(values) }
            metrics.visible = true
            metrics.approving("run", "a")
            now += 3
            val running = snapshot(RunStatus.RUNNING)
            metrics.recovered(running.copy(statusDetail = "waiting_for_budget"))
            metrics.recovered(running.copy(statusDetail = "waiting_for_recovery"))
            metrics.recovered(running.copy(statusDetail = "waiting_for_approval"))
            metrics.recovered(running.copy(run = running.run.copy(statusDetail = "waiting_for_approval")))
            metrics.recovered(running.copy(statusDetail = "cancelling"))
            metrics.recovered(snapshot(RunStatus.WAITING_FOR_APPROVAL))
            metrics.recovered(snapshot(RunStatus.COMPLETED, id = "stale"))
            now += 6
            metrics.recovered(snapshot(RunStatus.COMPLETED))
            metrics.recovered(snapshot(RunStatus.COMPLETED))

            metrics.approving("run", "b")
            now += 4
            metrics.recovered(snapshot(RunStatus.RUNNING))
            metrics.resumed("run", "run.resumed")
            testScheduler.advanceUntilIdle()
            assertEquals(
                listOf(ExperienceSample("approval_resume", 9), ExperienceSample("approval_resume", 4)),
                samples,
            )
        }

    @Test
    fun failedOrCancelledApprovalsNeverProduceResumeSamples() =
        runTest {
            val posts = mutableListOf<List<ExperienceSample>>()
            val metrics = ChatExperience(this, 1.0) { values, _ -> posts.add(values) }
            metrics.visible = true

            metrics.approving("run", "a")
            metrics.recovered(snapshot(RunStatus.FAILED))
            metrics.resumed("run", "message.delta")
            metrics.approving("run", "b")
            metrics.resumed("run", "run.cancelled")
            metrics.recovered(snapshot(RunStatus.RUNNING))
            testScheduler.advanceUntilIdle()
            assertTrue(posts.isEmpty())
        }

    private fun snapshot(
        status: RunStatus,
        approvalId: String? = null,
        id: String = "run",
    ) = RunRecovery(
        run = Run(id, "conversation", status),
        latestSequence = 3,
        partialContent = emptyList(),
        pendingApproval = approvalId?.let { PendingRunApproval(it, "Review", null) },
    )

    @Test
    fun backgroundDisabledAndOutOfBoundsMeasurementsAreDiscarded() =
        runTest {
            val posts = mutableListOf<List<ExperienceSample>>()
            val metrics = ChatExperience(this, 1.0) { values, _ -> posts.add(values) }
            metrics.visible = true
            val admitted = metrics.beginTurn()
            metrics.approvalReceived("run", "approval")
            val recovery = metrics.recover("run", "run", null)
            metrics.visible = false
            metrics.visible = true
            admitted("run")
            recovery?.finish("caught_up")
            metrics.approvalReceived("run", "approval")
            metrics.approvalDisplayed("approval")
            metrics.displayed("run", "first_text")
            metrics.beginPlayback()(-1)
            metrics.beginPlayback()(3600001)
            val disabled = ChatExperience(this, 0.0) { values, _ -> posts.add(values) }
            disabled.visible = true
            disabled.beginTurn()("run")
            disabled.displayed("run", "final_render")
            disabled.beginPlayback()(10)
            testScheduler.advanceUntilIdle()
            assertTrue(posts.isEmpty())
        }

    @Test
    fun batchesAreBoundedAndFailuresDoNotRetryOrFailChat() =
        runTest {
            val sizes = mutableListOf<Int>()
            val metrics =
                ChatExperience(this, 1.0) { values, _ ->
                    sizes.add(values.size)
                    error("unreachable")
                }
            repeat(40) { metrics.beginPlayback()(it.toLong()) }
            testScheduler.advanceUntilIdle()
            metrics.beginPlayback()(100)
            testScheduler.advanceUntilIdle()
            assertEquals(listOf(24, 1), sizes)
        }
}
