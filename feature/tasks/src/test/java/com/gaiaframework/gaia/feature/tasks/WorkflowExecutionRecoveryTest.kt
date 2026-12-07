package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.domain.features.WorkflowRepository
import com.gaiaframework.gaia.core.model.WorkflowCapabilities
import com.gaiaframework.gaia.core.model.WorkflowEventPage
import com.gaiaframework.gaia.core.model.WorkflowExecution
import com.gaiaframework.gaia.core.model.WorkflowRecord
import com.gaiaframework.gaia.core.model.WorkflowSnapshot
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

class WorkflowExecutionRecoveryTest {
    @get:Rule val main = MainDispatcherRule()
    private val repository = mockk<WorkflowRepository>()
    private val prior = WorkflowExecution("prior", "workflow", 1, 1, "completed", "native")
    private val accepted = prior.copy(id = "accepted", status = "pending")

    @Test
    fun startIsSentOnceWhenTheAcceptedRunCannotBeInspected() {
        coEvery { repository.start(any(), any(), any(), any(), any()) } returns accepted
        verifyRecovery { start() }
        coVerify(exactly = 1) { repository.start(any(), any(), any(), any(), any()) }
    }

    @Test
    fun rerunIsSentOnceWhenTheAcceptedRunCannotBeInspected() {
        coEvery { repository.rerun(prior.id, any()) } returns accepted
        verifyRecovery { rerun() }
        coVerify(exactly = 1) { repository.rerun(any(), any()) }
    }

    private fun verifyRecovery(launch: WorkflowsViewModel.() -> Unit) {
        val model = WorkflowsViewModel(repository, mockk())
        val graph = WorkflowGraphEditor.empty
        val capabilities = WorkflowCapabilities(listOf("native"), "native", listOf("output"))
        model.update {
            it.copy(
                selected = WorkflowRecord(prior.workflowId, "Example", 1, 1, graph, "active"),
                chosenVersion = 1,
                versions = listOf(WorkflowSnapshot(1, graph)),
                capabilities = capabilities,
                run = prior,
            )
        }
        coEvery { repository.steps(accepted.id) } throws IOException("Disconnected")
        model.launch()
        main.dispatcher.scheduler.runCurrent()
        assertEquals(accepted, model.current.run)
        assertEquals(accepted.id, model.current.requestedExecution)
        assertTrue(model.current.retryReads)

        coEvery { repository.capabilities() } returns capabilities
        coEvery { repository.execution(accepted.id) } returns accepted
        coEvery { repository.steps(accepted.id) } returns emptyList()
        coEvery { repository.events(accepted.id, 0) } returns WorkflowEventPage(emptyList(), 0, 0)
        coEvery { repository.executions(accepted.workflowId) } returns listOf(accepted, prior)
        model.launch()
        main.dispatcher.scheduler.runCurrent()
        assertNull(model.current.requestedExecution)
        assertEquals(accepted, model.current.run)
        coVerify(exactly = 1) { repository.execution(accepted.id) }
    }
}
