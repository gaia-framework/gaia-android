package com.gaiaframework.gaia.feature.assistants

import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.NewAssistant
import com.gaiaframework.gaia.core.model.ToolFunction
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<AssistantRepository>()

    @Test
    fun `catalog search preserves selection and survives a failed refresh`() =
        runTest(mainDispatcherRule.dispatcher) {
            val first = assistant("first").copy(name = "Trip planner", description = "Travel help", model = "model-a")
            val second = assistant("second").copy(name = "Editor", description = null, model = "model-b")
            coEvery { repository.assistants() } returns listOf(first, second)
            coEvery { repository.assistant("first") } returns first
            val viewModel = AssistantsViewModel(repository)
            advanceUntilIdle()

            listOf(" TRIP ", "travel", "MODEL-A").forEach { query ->
                viewModel.onAction(AssistantsAction.Search(query))
                assertEquals(listOf(first), viewModel.state.value.filteredItems)
            }
            viewModel.onAction(AssistantsAction.Select("first"))
            advanceUntilIdle()
            assertEquals(first, viewModel.state.value.selected)
            viewModel.onAction(AssistantsAction.CloseDetail)
            assertEquals("MODEL-A", viewModel.state.value.query)

            coEvery { repository.assistants() } throws IllegalStateException("Offline")
            viewModel.onAction(AssistantsAction.Refresh)
            advanceUntilIdle()
            assertEquals("Offline", viewModel.state.value.error)
            assertEquals(listOf(first), viewModel.state.value.filteredItems)

            coEvery { repository.assistants() } returns listOf(first, second)
            viewModel.onAction(AssistantsAction.Refresh)
            advanceUntilIdle()
            assertNull(viewModel.state.value.error)
            viewModel.onAction(AssistantsAction.Search("missing"))
            assertTrue(
                viewModel.state.value.filteredItems
                    .isEmpty(),
            )
            viewModel.onAction(AssistantsAction.Search(""))
            assertEquals(listOf(first, second), viewModel.state.value.filteredItems)
        }

    @Test
    fun `stale detail after an acknowledged policy write cannot replace the policy while fresh reads remain authoritative`() =
        runTest(mainDispatcherRule.dispatcher) {
            val initial = assistant("one")
            val stale = CompletableDeferred<Assistant>()
            val saved = CompletableDeferred<Assistant>()
            coEvery { repository.assistants() } returns listOf(initial)
            coEvery { repository.assistant("one") } returns initial
            coEvery { repository.updateDelegation("one", true) } coAnswers { saved.await() }
            val model = AssistantsViewModel(repository)
            advanceUntilIdle()
            model.onAction(AssistantsAction.Select("one"))
            advanceUntilIdle()
            model.onAction(AssistantsAction.SetDelegation(true))
            runCurrent()
            model.onAction(AssistantsAction.CloseDetail)
            coEvery { repository.assistant("one") } coAnswers { stale.await() }
            model.onAction(AssistantsAction.Select("one"))
            runCurrent()
            saved.complete(initial.copy(delegationEnabled = true))
            runCurrent()
            stale.complete(initial)
            advanceUntilIdle()
            assertTrue(checkNotNull(model.state.value.selected).delegationEnabled)
            coEvery { repository.assistant("one") } returns initial
            model.onAction(AssistantsAction.Select("one"))
            advanceUntilIdle()
            assertFalse(checkNotNull(model.state.value.selected).delegationEnabled)
        }

    @Test
    fun `stale lists started during a policy write retain its acknowledgement while later lists remain authoritative`() =
        runTest(mainDispatcherRule.dispatcher) {
            val initial = assistant("one")
            val stale = CompletableDeferred<List<Assistant>>()
            val saved = CompletableDeferred<Assistant>()
            coEvery { repository.assistants() } returns listOf(initial)
            coEvery { repository.assistant("one") } returns initial
            coEvery { repository.updateDelegation("one", true) } coAnswers { saved.await() }
            val model = AssistantsViewModel(repository)
            advanceUntilIdle()
            model.onAction(AssistantsAction.Select("one"))
            advanceUntilIdle()
            model.onAction(AssistantsAction.SetDelegation(true))
            coEvery { repository.assistants() } coAnswers { stale.await() }
            model.onAction(AssistantsAction.Refresh)
            runCurrent()
            saved.complete(initial.copy(delegationEnabled = true))
            runCurrent()
            stale.complete(listOf(initial))
            advanceUntilIdle()
            assertTrue(
                model.state.value.items
                    .single()
                    .delegationEnabled,
            )
            coEvery { repository.assistants() } returns listOf(initial)
            model.onAction(AssistantsAction.Refresh)
            advanceUntilIdle()
            assertFalse(
                model.state.value.items
                    .single()
                    .delegationEnabled,
            )
        }

    @Test
    fun `a detail read cannot reopen a departed editor`() =
        runTest(mainDispatcherRule.dispatcher) {
            val pending = CompletableDeferred<Assistant>()
            coEvery { repository.assistants() } returns listOf(assistant("one"))
            coEvery { repository.assistant("one") } coAnswers { pending.await() }
            val model = AssistantsViewModel(repository)
            advanceUntilIdle()
            model.onAction(AssistantsAction.Select("one"))
            runCurrent()
            model.onAction(AssistantsAction.CloseDetail)
            model.onAction(AssistantsAction.New)
            pending.complete(assistant("one"))
            advanceUntilIdle()
            assertNull(model.state.value.selected)
            assertEquals(AssistantDraft(), model.state.value.draft)
            assertFalse(model.state.value.loading)
        }

    @Test
    fun `a late older list cannot replace a newer list`() =
        runTest(mainDispatcherRule.dispatcher) {
            val older = CompletableDeferred<List<Assistant>>()
            coEvery { repository.assistants() } returns emptyList()
            val model = AssistantsViewModel(repository)
            advanceUntilIdle()
            coEvery { repository.assistants() } coAnswers { older.await() }
            model.onAction(AssistantsAction.Refresh)
            runCurrent()
            coEvery { repository.assistants() } returns listOf(assistant("newer"))
            model.onAction(AssistantsAction.Refresh)
            runCurrent()
            older.complete(listOf(assistant("older")))
            advanceUntilIdle()
            assertEquals(
                "newer",
                model.state.value.items
                    .single()
                    .id,
            )
        }

    @Test
    fun `a policy response for another Assistant fails without replacing the selected record`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.assistants() } returns listOf(assistant("one"))
            coEvery { repository.assistant("one") } returns assistant("one")
            coEvery { repository.updateDelegation("one", true) } returns assistant("other").copy(delegationEnabled = true)
            val model = AssistantsViewModel(repository)
            advanceUntilIdle()
            model.onAction(AssistantsAction.Select("one"))
            advanceUntilIdle()
            model.onAction(AssistantsAction.SetDelegation(true))
            advanceUntilIdle()
            assertEquals(
                "one",
                model.state.value.selected
                    ?.id,
            )
            assertFalse(checkNotNull(model.state.value.selected).delegationEnabled)
            assertFalse(model.state.value.busy)
            assertEquals("Assistant policy identity changed.", model.state.value.error)
        }

    @Test
    fun `delegation opt-in survives Assistant creation and an explicit disable updates the selected record`() =
        runTest(mainDispatcherRule.dispatcher) {
            val created = assistant("created").copy(delegationEnabled = true)
            coEvery { repository.assistants() } returns listOf(created)
            coEvery { repository.create(any()) } returns created
            coEvery { repository.updateDelegation("created", false) } returns created.copy(delegationEnabled = false)
            val model = AssistantsViewModel(repository)
            advanceUntilIdle()
            model.onAction(AssistantsAction.New)
            model.onAction(
                AssistantsAction.UpdateDraft(
                    AssistantDraft(name = "Helper", model = "model", instructions = "Help.", delegationEnabled = true),
                ),
            )
            model.onAction(AssistantsAction.Save)
            advanceUntilIdle()
            coVerify { repository.create(match { it.delegationEnabled }) }
            model.onAction(AssistantsAction.SetDelegation(false))
            advanceUntilIdle()
            assertFalse(checkNotNull(model.state.value.selected).delegationEnabled)
            assertFalse(
                model.state.value.items
                    .single()
                    .delegationEnabled,
            )
        }

    @Test
    fun `initial load and detail selection expose repository data`() =
        runTest(mainDispatcherRule.dispatcher) {
            val first = assistant("one")
            coEvery { repository.assistants() } returns listOf(first)
            coEvery { repository.assistant("one") } returns first
            val viewModel = AssistantsViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(AssistantsAction.Select("one"))
            advanceUntilIdle()

            assertFalse(viewModel.state.value.loading)
            assertEquals(listOf(first), viewModel.state.value.items)
            assertEquals(first, viewModel.state.value.selected)
        }

    @Test
    fun `save validates required fields without calling repository`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.assistants() } returns emptyList()
            val viewModel = AssistantsViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(AssistantsAction.New)
            viewModel.onAction(AssistantsAction.Save)

            assertEquals("Name, model, and instructions are required.", viewModel.state.value.error)
            coVerify(exactly = 0) { repository.create(any()) }
        }

    @Test
    fun `save normalizes tools and refreshes the collection`() =
        runTest(mainDispatcherRule.dispatcher) {
            val created = assistant("created")
            coEvery { repository.assistants() } returnsMany listOf(emptyList(), listOf(created))
            coEvery {
                repository.create(
                    NewAssistant(
                        name = "Helper",
                        description = "Description",
                        model = "model",
                        instructions = "Instructions",
                        tools = listOf("calendar", "search"),
                    ),
                )
            } returns created
            val viewModel = AssistantsViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(AssistantsAction.New)
            viewModel.onAction(
                AssistantsAction.UpdateDraft(
                    AssistantDraft(
                        name = " Helper ",
                        description = " Description ",
                        model = " model ",
                        instructions = " Instructions ",
                        tools = "calendar, search, calendar",
                    ),
                ),
            )
            viewModel.onAction(AssistantsAction.Save)
            advanceUntilIdle()

            assertEquals(created, viewModel.state.value.selected)
            assertEquals(listOf(created), viewModel.state.value.items)
            assertFalse(viewModel.state.value.busy)
            assertNull(viewModel.state.value.draft)
        }

    @Test
    fun `chat launch is one shot state`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.assistants() } returns emptyList()
            val viewModel = AssistantsViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(AssistantsAction.StartChat("assistant"))
            assertEquals("assistant", viewModel.state.value.chatAssistantId)
            viewModel.onAction(AssistantsAction.ConsumeChatLaunch)
            assertNull(viewModel.state.value.chatAssistantId)
            assertTrue(
                viewModel.state.value.items
                    .isEmpty(),
            )
        }

    @Test
    fun `late delegation response updates the list without reopening a closed editor`() =
        runTest(mainDispatcherRule.dispatcher) {
            val initial = assistant("one").copy(delegationEnabled = true)
            val pending = CompletableDeferred<Assistant>()
            coEvery { repository.assistants() } returns listOf(initial)
            coEvery { repository.assistant("one") } returns initial
            coEvery { repository.updateDelegation("one", false) } coAnswers { pending.await() }
            val model = AssistantsViewModel(repository)
            advanceUntilIdle()
            model.onAction(AssistantsAction.Select("one"))
            advanceUntilIdle()
            model.onAction(AssistantsAction.SetDelegation(false))
            runCurrent()
            model.onAction(AssistantsAction.CloseDetail)
            model.onAction(AssistantsAction.New)
            pending.complete(initial.copy(delegationEnabled = false))
            advanceUntilIdle()
            assertNull(model.state.value.selected)
            assertEquals(AssistantDraft(), model.state.value.draft)
            assertFalse(
                model.state.value.items
                    .single()
                    .delegationEnabled,
            )
        }

    @Test
    fun `chat launch waits for delegation save even if refresh fails or selection closes`() =
        runTest(mainDispatcherRule.dispatcher) {
            val initial = assistant("one").copy(delegationEnabled = true)
            val pending = CompletableDeferred<Assistant>()
            coEvery { repository.assistants() } returns listOf(initial)
            coEvery { repository.assistant("one") } returns initial
            coEvery { repository.updateDelegation("one", false) } coAnswers { pending.await() }
            val model = AssistantsViewModel(repository)
            advanceUntilIdle()
            model.onAction(AssistantsAction.Select("one"))
            advanceUntilIdle()
            model.onAction(AssistantsAction.SetDelegation(false))
            model.onAction(AssistantsAction.StartChat("one"))
            assertNull(model.state.value.chatAssistantId)
            runCurrent()
            coEvery { repository.assistants() } throws IllegalStateException("Refresh offline")
            model.onAction(AssistantsAction.Refresh)
            model.onAction(AssistantsAction.CloseDetail)
            runCurrent()
            assertTrue(model.state.value.busy)
            model.onAction(AssistantsAction.StartChat("one"))
            assertNull(model.state.value.chatAssistantId)
            pending.complete(initial.copy(delegationEnabled = false))
            advanceUntilIdle()
            model.onAction(AssistantsAction.StartChat("one"))
            assertEquals("one", model.state.value.chatAssistantId)
            assertFalse(
                model.state.value.items
                    .single()
                    .delegationEnabled,
            )
        }

    @Test
    fun `late catalog result preserves a custom draft and selected tool ids`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.assistants() } returns emptyList()
            val result = CompletableDeferred<ImageCatalog>()
            val catalogs =
                object : ImageCatalogRepository {
                    override suspend fun discover() = result.await()
                }
            val viewModel = AssistantsViewModel(repository, catalogs)
            advanceUntilIdle()
            viewModel.onAction(AssistantsAction.New)
            advanceUntilIdle()
            val custom = AssistantDraft(model = "custom/model", tools = "custom_tool, search")
            viewModel.onAction(AssistantsAction.UpdateDraft(custom))
            result.complete(
                ImageCatalog(
                    chatModels = listOf(CatalogModel("provider/model", "Model", "llm")),
                    tools = listOf(ToolFunction("search", "Search", "web")),
                ),
            )
            advanceUntilIdle()
            assertEquals(custom, viewModel.state.value.draft)
            assertEquals(
                "provider/model",
                viewModel.state.value.catalog.chatModels
                    .single()
                    .id,
            )
            assertFalse(viewModel.state.value.catalogLoading)
        }

    @Test
    fun `catalog failure permits manual creation and retry keeps the draft`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.assistants() } returns emptyList()
            val catalogs = mockk<ImageCatalogRepository>()
            coEvery { catalogs.discover() } throws IllegalStateException("Offline") andThen ImageCatalog()
            val viewModel = AssistantsViewModel(repository, catalogs)
            advanceUntilIdle()
            viewModel.onAction(AssistantsAction.New)
            advanceUntilIdle()
            assertTrue(viewModel.state.value.catalog.discoveryFailed)
            val draft = AssistantDraft(name = "Custom", model = "custom/model", instructions = "Test", tools = "custom_tool")
            viewModel.onAction(AssistantsAction.UpdateDraft(draft))
            viewModel.onAction(AssistantsAction.RetryCatalog)
            advanceUntilIdle()
            assertFalse(viewModel.state.value.catalog.discoveryFailed)
            assertEquals(draft, viewModel.state.value.draft)
        }

    @Test fun `stale refresh failure cannot finish an active deletion or resurrect its result`() =
        runTest(mainDispatcherRule.dispatcher) {
            val original = assistant("one")
            coEvery { repository.assistants() } returns listOf(original)
            val vm = AssistantsViewModel(repository)
            advanceUntilIdle()
            val stale = CompletableDeferred<List<Assistant>>()
            coEvery { repository.assistants() } coAnswers { stale.await() }
            vm.onAction(AssistantsAction.Refresh)
            runCurrent()
            val deleted = CompletableDeferred<Unit>()
            coEvery { repository.delete(original.id) } coAnswers { deleted.await() }
            vm.onAction(AssistantsAction.Delete(original.id))
            runCurrent()
            stale.completeExceptionally(IllegalStateException("Stale failure"))
            runCurrent()
            assertTrue(vm.state.value.busy)
            assertNull(vm.state.value.error)
            coEvery { repository.assistants() } throws IllegalStateException("Reload unavailable")
            deleted.complete(Unit)
            advanceUntilIdle()
            assertTrue(
                vm.state.value.items
                    .isEmpty(),
            )
            assertEquals("Reload unavailable", vm.state.value.error)
            assertFalse(vm.state.value.busy)
        }

    @Test fun `creation invalidates earlier reads and retains the new assistant if reload fails`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.assistants() } returns emptyList()
            val vm = AssistantsViewModel(repository)
            advanceUntilIdle()
            val stale = CompletableDeferred<List<Assistant>>()
            coEvery { repository.assistants() } coAnswers { stale.await() }
            vm.onAction(AssistantsAction.Refresh)
            runCurrent()
            vm.onAction(AssistantsAction.New)
            vm.onAction(AssistantsAction.UpdateDraft(AssistantDraft(name = "New", model = "model", instructions = "Instructions")))
            val created = assistant("created")
            val mutation = CompletableDeferred<Assistant>()
            coEvery { repository.create(any()) } coAnswers { mutation.await() }
            vm.onAction(AssistantsAction.Save)
            runCurrent()
            stale.complete(listOf(assistant("stale")))
            runCurrent()
            assertTrue(
                vm.state.value.items
                    .isEmpty(),
            )
            assertTrue(vm.state.value.busy)
            coEvery { repository.assistants() } throws IllegalStateException("Reload unavailable")
            mutation.complete(created)
            advanceUntilIdle()
            assertEquals(listOf(created), vm.state.value.items)
            assertEquals(created, vm.state.value.selected)
            assertEquals("Reload unavailable", vm.state.value.error)
        }

    private fun assistant(id: String) =
        Assistant(
            id = id,
            name = "Assistant $id",
            description = null,
            model = "model",
            instructions = "Instructions",
        )
}
