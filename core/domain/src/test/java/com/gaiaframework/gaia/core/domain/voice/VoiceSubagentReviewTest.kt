package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentPage
import com.gaiaframework.gaia.core.model.VoiceSessionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceSubagentReviewTest {
    private val runs = mockk<RunRepository>()
    private val workers = mockk<SubagentRepository>()
    private val conversations = mockk<ConversationRepository>()
    private val decisions = mockk<VoiceApprovalDecisionStore>()
    private val media = mockk<MediaRepository>()
    private val child =
        Subagent(
            "child",
            "parent",
            "parent",
            "child-conversation",
            "open",
            1,
            currentRunId = "child-run",
            currentRunStatus = "running",
            currentRunStatusDetail = "waiting_for_approval",
        )

    @Test
    fun `child attention survives dismissed activity and ended audio then settles from canonical state`() =
        runTest {
            coEvery { decisions.pending(any()) } returns null
            coEvery { runs.recovery("parent") } returns parent("parent")
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(child))
            val session =
                MutableStateFlow(VoiceSessionState(sessionId = "session", conversationId = "conversation", taskRunIds = listOf("parent")))
            val review = VoiceCallReview(runs, media, conversations, decisions, subagents = workers)
            review.bind(backgroundScope, session)
            runCurrent()
            assertTrue(review.supportsSubagents)
            assertTrue(
                review.state.value.subagents
                    .getValue("parent")
                    .needsAttention,
            )
            coEvery { runs.recovery("parent") } returns parent("parent", RunStatus.COMPLETED)
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(child.copy(state = "closed", currentRunId = null)))
            advanceTimeBy(2000)
            runCurrent()
            assertFalse(
                review.state.value.subagents
                    .getValue("parent")
                    .needsAttention,
            )
            assertEquals(
                "closed",
                review.state.value.subagents
                    .getValue("parent")
                    .workers
                    .single()
                    .state,
            )
            review.clear()
            assertTrue(
                review.state.value.subagents
                    .isEmpty(),
            )
        }

    @Test
    fun `one failed parent cannot prevent a later accepted task from exposing child approval`() =
        runTest {
            coEvery { decisions.pending(any()) } returns null
            coEvery { runs.recovery("failed-parent") } throws IOException("Offline")
            coEvery { runs.recovery("parent") } returns parent("parent")
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(child))
            val session =
                MutableStateFlow(
                    VoiceSessionState(
                        sessionId = "session",
                        conversationId = "conversation",
                        taskRunIds = listOf("failed-parent", "parent"),
                    ),
                )
            val review = VoiceCallReview(runs, media, conversations, decisions, subagents = workers)
            review.bind(backgroundScope, session)
            runCurrent()
            assertTrue(
                review.state.value.subagents
                    .getValue("parent")
                    .needsAttention,
            )
            coVerify(exactly = 0) { workers.list("failed-parent", any()) }
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(child.copy(parentRunId = "foreign")))
            advanceTimeBy(2000)
            runCurrent()
            val retained =
                review.state.value.subagents
                    .getValue("parent")
            assertEquals(child, retained.workers.single())
            assertTrue(retained.error != null)
        }

    private fun parent(
        id: String,
        status: RunStatus = RunStatus.WAITING_FOR_SUBAGENTS,
    ) = RunRecovery(Run(id, "conversation", status), 1, emptyList(), null)
}
