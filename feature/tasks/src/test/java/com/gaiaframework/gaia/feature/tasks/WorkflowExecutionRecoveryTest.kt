package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.domain.features.WorkflowRepository
import com.gaiaframework.gaia.core.model.WorkflowCapabilities
import com.gaiaframework.gaia.core.model.WorkflowEvent
import com.gaiaframework.gaia.core.model.WorkflowEventPage
import com.gaiaframework.gaia.core.model.WorkflowExecution
import com.gaiaframework.gaia.core.model.WorkflowPage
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
    fun rerunChecksTheHistoricalVersionWhenANewerVersionIsSelected() {
        val model = editingModel()
        val graph = WorkflowGraphEditor.empty
        model.update {
            it.copy(
                run = prior,
                chosenVersion = 2,
                versions = listOf(WorkflowSnapshot(2, graph)),
                capabilities = WorkflowCapabilities(listOf("native"), "native", listOf("output")),
            )
        }
        coEvery { repository.version(prior.workflowId, prior.version) } returns JsonObject(graph + ("schemaVersion" to JsonPrimitive(99)))

        model.rerun()
        main.dispatcher.scheduler.runCurrent()

        assertTrue(model.current.message.contains("newer server or app"))
        coVerify(exactly = 0) { repository.rerun(any(), any()) }
    }

    @Test
    fun pollOnlyAppendsNewPagesAndRetriesFromTheLastSuccessfulCursor() =
        runTest(main.dispatcher) {
            val model = editingModel()
            val running = prior.copy(status = "running")
            val latest = running.copy(sequence = 3)

            fun event(sequence: Int) = WorkflowEvent(sequence, "event", "")

            model.update { it.copy(run = running, events = listOf(event(1))) }
            coEvery { repository.execution(prior.id) } returns latest
            coEvery { repository.steps(prior.id) } returns emptyList()
            coEvery { repository.executions(prior.workflowId) } returns listOf(latest)
            coEvery { repository.events(prior.id, 1) } returns WorkflowEventPage(listOf(event(2)), 2, 3)
            coEvery { repository.events(prior.id, 2) } throws IOException("Disconnected")

            model.poll()
            assertEquals(listOf(event(1)), model.current.events)
            coEvery { repository.events(prior.id, 2) } returns WorkflowEventPage(listOf(event(3)), 3, 3)
            model.poll()

            assertEquals(listOf(event(1), event(2), event(3)), model.current.events)
            assertEquals(latest, model.current.run)
            coVerify(exactly = 0) { repository.events(prior.id, 0) }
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

    @Test
    fun inputStaysWithItsWorkflowEvenIfTheNextHistoryReadFails() =
        runTest(main.dispatcher) {
            val model = editingModel()
            val first = requireNotNull(model.current.selected)
            val second = first.copy(id = "other")
            val input = """{"shipment":"private"}"""
            coEvery { repository.capabilities() } returns WorkflowCapabilities(listOf("native"), "native", listOf("output"))
            coEvery { repository.versions(any()) } returns emptyList()
            coEvery { repository.executions(first.id) } returns emptyList()
            coEvery { repository.bindings(first.id) } returns emptyList()
            coEvery { repository.executions(second.id) } throws IOException("Disconnected")

            model.editInput(input)
            model.open(first)
            assertEquals(input, model.current.input)

            model.update { it.copy(prompts = mapOf("gate" to "Earlier question"), requestedExecution = prior.id) }
            coEvery { repository.get(second.id) } returns second
            model.select(second.id)
            main.dispatcher.scheduler.runCurrent()

            assertEquals(second, model.current.selected)
            assertEquals("{}", model.current.input)
            assertTrue(model.current.prompts.isEmpty())
            assertNull(model.current.requestedExecution)
            assertTrue(model.current.retryReads)
        }

    @Test
    fun acceptedImportClearsTheTemplateEvenWhenReopeningTheDraftFails() {
        val model = editingModel()
        val created = requireNotNull(model.current.selected).copy(id = "created", name = "New draft")
        coEvery { repository.importTemplate(any(), any()) } returns created
        coEvery { repository.capabilities() } throws IOException("Disconnected")
        coEvery { repository.list(any(), any(), any()) } returns WorkflowPage(listOf(created), null)
        model.update { it.copy(template = "{}") }

        model.importTemplate(model.current.template, "{}")
        main.dispatcher.scheduler.runCurrent()

        assertEquals("", model.current.template)
        assertTrue(model.current.message.contains("Imported New draft"))
        assertEquals(listOf(created), model.current.catalog.records)
        coVerify(exactly = 1) { repository.importTemplate(any(), any()) }
        coVerify(exactly = 0) { repository.get(any()) }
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
