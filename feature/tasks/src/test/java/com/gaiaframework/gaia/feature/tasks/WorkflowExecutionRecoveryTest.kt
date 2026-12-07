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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun lifecycleRefreshKeepsTheEditorInteractiveDuringNetworkReads() =
        runTest(main.dispatcher) {
            val model = editingModel()
            val ready = CompletableDeferred<Unit>()
            coEvery { repository.bindings(prior.workflowId) } returns emptyList()
            coEvery { repository.executions(prior.workflowId) } coAnswers {
                ready.await()
                listOf(prior)
            }

            val refresh = async(start = CoroutineStart.UNDISPATCHED) { model.refreshActivity() }
            assertFalse(model.current.busy)
            model.editName("Pending edit")
            ready.complete(Unit)
            refresh.await()

            assertEquals("Pending edit", model.current.name)
            assertEquals(listOf(prior), model.current.executions)
        }

    @Test
    fun lifecycleRefreshDiscardsAResponseAfterTheWorkflowChanges() =
        runTest(main.dispatcher) {
            val model = editingModel()
            val ready = CompletableDeferred<Unit>()
            coEvery { repository.bindings(prior.workflowId) } returns emptyList()
            coEvery { repository.executions(prior.workflowId) } coAnswers {
                ready.await()
                listOf(prior)
            }

            val refresh = async(start = CoroutineStart.UNDISPATCHED) { model.refreshActivity() }
            model.update { it.copy(selected = it.selected?.copy(id = "another-workflow")) }
            ready.complete(Unit)
            refresh.await()

            assertTrue(model.current.executions.isEmpty())
        }

    private fun editingModel() =
        WorkflowsViewModel(repository, mockk()).also { model ->
            model.update {
                it.copy(
                    selected = WorkflowRecord(prior.workflowId, "Example", 1, 1, WorkflowGraphEditor.empty, "active"),
                    libraryVisible = false,
                )
            }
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
