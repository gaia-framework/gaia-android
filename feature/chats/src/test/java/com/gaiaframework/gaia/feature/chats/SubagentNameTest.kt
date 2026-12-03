package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.SubagentPage
import com.gaiaframework.gaia.core.model.SubagentRunPage
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SubagentNameTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val authorization = kotlinx.coroutines.flow.MutableStateFlow<String?>("owner-a")
    private val workers =
        mockk<SubagentRepository>().apply {
            every { authorizationScope } returns authorization
            every { pendingOperation() } returns null
        }
    private val runs = mockk<RunRepository>()
    private val conversations = mockk<ConversationRepository>()

    init {
        coEvery { conversations.effectiveDelegationEnabled("conversation") } returns true
        coEvery { runs.run(any()) } coAnswers { runs.list("conversation").first { it.id == firstArg<String>() } }
    }

    private val parent = Run("parent", "conversation", RunStatus.RUNNING)
    private val childRun = Run("child-run", "child-conversation", RunStatus.RUNNING)
    private val child = Subagent("child", "parent", "parent", "child-conversation", "open", 1, "child-run", "child-run")

    init {
        coEvery { workers.followUpForParent(any(), any(), any(), any()) } coAnswers {
            workers.followUp(firstArg(), secondArg(), thirdArg())
        }
    }

    @Test
    fun `partial list detail and close retain an observed name and full assignment`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            val named = child.copy(name = "Source reviewer", assignment = "Full original assignment")
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(named))
            coEvery { workers.get("child") } returns child.copy(name = " ")
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.selectWorker("child")
            runCurrent()
            assertEquals(
                "Source reviewer",
                model.state.value.selectedWorker
                    ?.name,
            )
            assertEquals(
                "Full original assignment",
                model.state.value.selectedWorker
                    ?.assignment,
            )
            coEvery { workers.list("parent", null) } returns SubagentPage(listOf(child))
            advanceTimeBy(3_000)
            runCurrent()
            assertEquals(
                "Source reviewer",
                model.state.value.selectedWorker
                    ?.name,
            )
            coEvery { workers.close("child") } returns child.copy(state = "closed", currentRunId = null)
            coEvery { workers.list("parent", null) } throws IOException("Refresh unavailable")
            model.closeWorker()
            runCurrent()
            assertEquals(
                "closed",
                model.state.value.selectedWorker
                    ?.state,
            )
            assertEquals(
                "Source reviewer",
                model.state.value.selectedWorker
                    ?.name,
            )
            assertEquals(
                "Full original assignment",
                model.state.value.selectedWorker
                    ?.assignment,
            )
            model.clearPrivateState()
            assertEquals(emptyList<Subagent>(), model.state.value.workers)
            assertEquals(emptyList<SubagentTaskGroup>(), model.state.value.taskGroups)
            model.stopObserving()
        }

    @Test
    fun `manual spawn requires a valid name and sends the trimmed original name`() =
        runTest(dispatcher.dispatcher) {
            configure(RunRecovery(childRun, 1, emptyList(), null))
            coEvery { workers.list("parent", null) } returns SubagentPage(emptyList())
            coEvery { workers.spawn("parent", "Research", null, any(), "Researcher") } throws IOException("Lost response")
            val model = SubagentsViewModel(workers, runs, conversations)
            model.observe("conversation", "parent")
            runCurrent()
            model.draftChanged("Research")
            model.submit()
            model.draftChanged(name = "Invalid\nname")
            model.submit()
            runCurrent()
            coVerify(exactly = 0) { workers.spawn(any(), any(), any(), any(), any()) }
            model.draftChanged(name = "  Researcher  ")
            model.submit()
            runCurrent()
            coVerify(exactly = 1) { workers.spawn("parent", "Research", null, any(), "Researcher") }
            assertEquals("  Researcher  ", model.state.value.nameDraft)
            model.stopObserving()
        }

    private fun configure(recovery: RunRecovery) {
        coEvery { runs.subagentParents(any()) } coAnswers { runs.list(firstArg()) }
        coEvery { runs.list("conversation") } returns listOf(parent)
        coEvery { workers.list("parent", null) } returns SubagentPage(listOf(child))
        coEvery { workers.get("child") } returns child
        coEvery { workers.runs("child", null) } returns SubagentRunPage(listOf(childRun))
        coEvery { runs.recovery("child-run") } returns recovery
        coEvery { conversations.messages("child-conversation", true) } returns emptyList()
    }
}
