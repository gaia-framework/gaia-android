package com.gaiaframework.gaia.feature.prompts

import com.gaiaframework.gaia.core.domain.features.PromptRepository
import com.gaiaframework.gaia.core.model.Prompt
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
class PromptsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<PromptRepository>()

    @Test
    fun `search matches names descriptions and variables and survives retry and detail`() =
        runTest(mainDispatcherRule.dispatcher) {
            val first = prompt().copy(id = "first", name = "Trip planner", description = "Travel help", variables = listOf("destination"))
            val second = prompt().copy(id = "second", name = "Editor", description = null, variables = listOf("tone"))
            coEvery { repository.prompts() } returns listOf(first, second)
            val viewModel = PromptsViewModel(repository)
            advanceUntilIdle()

            listOf(" TRIP ", "travel", "DESTINATION").forEach { query ->
                viewModel.onAction(PromptsAction.Search(query))
                assertEquals(listOf(first), viewModel.state.value.filteredItems)
            }
            viewModel.onAction(PromptsAction.Select(first))
            viewModel.onAction(PromptsAction.Close)
            assertEquals("DESTINATION", viewModel.state.value.query)

            coEvery { repository.prompts() } throws IllegalStateException("Offline")
            viewModel.onAction(PromptsAction.Refresh)
            advanceUntilIdle()
            assertEquals("Offline", viewModel.state.value.error)
            assertEquals(listOf(first), viewModel.state.value.filteredItems)

            coEvery { repository.prompts() } returns listOf(first, second)
            viewModel.onAction(PromptsAction.Refresh)
            advanceUntilIdle()
            assertNull(viewModel.state.value.error)
            viewModel.onAction(PromptsAction.Search("missing"))
            assertEquals(emptyList<Prompt>(), viewModel.state.value.filteredItems)
            viewModel.onAction(PromptsAction.Search(""))
            assertEquals(listOf(first, second), viewModel.state.value.filteredItems)
        }

    @Test
    fun `fill requires every variable and produces a one shot chat prompt`() =
        runTest(mainDispatcherRule.dispatcher) {
            val prompt = prompt()
            coEvery { repository.prompts() } returns listOf(prompt)
            val viewModel = PromptsViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(PromptsAction.Fill(prompt))
            viewModel.onAction(PromptsAction.SetVariable("topic", "Android"))
            viewModel.onAction(PromptsAction.Run)
            assertEquals("Enter a value for tone.", viewModel.state.value.error)

            viewModel.onAction(PromptsAction.SetVariable("tone", "concise"))
            viewModel.onAction(PromptsAction.Run)
            assertEquals("Explain Android in a concise style.", viewModel.state.value.chatPrompt)
            viewModel.onAction(PromptsAction.ConsumeChatLaunch)
            assertNull(viewModel.state.value.chatPrompt)
        }

    @Test
    fun `save rejects invalid variable names before mutation`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.prompts() } returns emptyList()
            val viewModel = PromptsViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(PromptsAction.New)
            viewModel.onAction(
                PromptsAction.UpdateDraft(
                    PromptDraft(name = "Invalid", template = "Hello {{Display Name}}"),
                ),
            )
            viewModel.onAction(PromptsAction.Save)

            assertEquals(
                "Variable names must use lowercase letters, digits, and underscores.",
                viewModel.state.value.error,
            )
            coVerify(exactly = 0) { repository.save(any(), any(), any(), any()) }
        }

    @Test
    fun `save trims metadata but preserves the prompt template`() =
        runTest(mainDispatcherRule.dispatcher) {
            val saved = prompt()
            coEvery { repository.prompts() } returnsMany listOf(emptyList(), listOf(saved))
            coEvery {
                repository.save(
                    id = null,
                    name = "Prompt",
                    description = "Description",
                    template = "  Keep {{topic}} spacing  ",
                )
            } returns saved
            val viewModel = PromptsViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(PromptsAction.New)
            viewModel.onAction(
                PromptsAction.UpdateDraft(
                    PromptDraft(
                        name = " Prompt ",
                        description = " Description ",
                        template = "  Keep {{topic}} spacing  ",
                    ),
                ),
            )
            viewModel.onAction(PromptsAction.Save)
            advanceUntilIdle()

            assertEquals(saved, viewModel.state.value.selected)
            assertEquals(listOf(saved), viewModel.state.value.items)
            assertFalse(viewModel.state.value.busy)
        }

    @Test fun `latest refresh owns results and errors`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.prompts() } returns listOf(prompt())
            val vm = PromptsViewModel(repository)
            advanceUntilIdle()
            val stale = CompletableDeferred<List<Prompt>>()
            coEvery { repository.prompts() } coAnswers { stale.await() }
            vm.onAction(PromptsAction.Refresh)
            runCurrent()
            val updated = prompt().copy(name = "Updated")
            coEvery { repository.prompts() } returns listOf(updated)
            vm.onAction(PromptsAction.Refresh)
            advanceUntilIdle()
            stale.completeExceptionally(IllegalStateException("Stale failure"))
            advanceUntilIdle()
            assertEquals(listOf(updated), vm.state.value.items)
            assertNull(vm.state.value.error)
            assertFalse(vm.state.value.loading)
        }

    @Test fun `deletion invalidates old reads and remains removed if reload fails`() =
        runTest(mainDispatcherRule.dispatcher) {
            val original = prompt()
            coEvery { repository.prompts() } returns listOf(original)
            val vm = PromptsViewModel(repository)
            advanceUntilIdle()
            val stale = CompletableDeferred<List<Prompt>>()
            coEvery { repository.prompts() } coAnswers { stale.await() }
            vm.onAction(PromptsAction.Refresh)
            runCurrent()
            val deleted = CompletableDeferred<Unit>()
            coEvery { repository.delete(original.id) } coAnswers { deleted.await() }
            vm.onAction(PromptsAction.Delete(original.id))
            runCurrent()
            vm.onAction(PromptsAction.Refresh)
            vm.onAction(PromptsAction.Delete(original.id))
            runCurrent()
            coVerify(exactly = 2) { repository.prompts() }
            coVerify(exactly = 1) { repository.delete(original.id) }
            coEvery { repository.prompts() } throws IllegalStateException("Reload unavailable")
            deleted.complete(Unit)
            advanceUntilIdle()
            stale.complete(listOf(original))
            advanceUntilIdle()
            assertTrue(
                vm.state.value.items
                    .isEmpty(),
            )
            assertEquals("Reload unavailable", vm.state.value.error)
            assertFalse(vm.state.value.loading)
            assertFalse(vm.state.value.busy)
        }

    @Test fun `save ignores a pre-mutation refresh while preserving the saved metadata`() =
        runTest(mainDispatcherRule.dispatcher) {
            val original = prompt()
            val saved = original.copy(name = "Saved")
            coEvery { repository.prompts() } returns listOf(original)
            val vm = PromptsViewModel(repository)
            advanceUntilIdle()
            val stale = CompletableDeferred<List<Prompt>>()
            coEvery { repository.prompts() } coAnswers { stale.await() }
            vm.onAction(PromptsAction.Refresh)
            runCurrent()
            vm.onAction(PromptsAction.Edit(original))
            vm.onAction(PromptsAction.UpdateDraft(PromptDraft(original.id, saved.name, "", original.template.orEmpty())))
            val mutation = CompletableDeferred<Prompt>()
            coEvery { repository.save(any(), any(), any(), any()) } coAnswers { mutation.await() }
            vm.onAction(PromptsAction.Save)
            runCurrent()
            stale.complete(listOf(original.copy(name = "Stale")))
            runCurrent()
            assertTrue(vm.state.value.busy)
            assertEquals(listOf(original), vm.state.value.items)
            coEvery { repository.prompts() } returns listOf(saved)
            mutation.complete(saved)
            advanceUntilIdle()
            assertEquals(listOf(saved), vm.state.value.items)
            assertEquals(saved, vm.state.value.selected)
            assertNull(vm.state.value.error)
        }

    private fun prompt() =
        Prompt(
            id = "prompt",
            name = "Prompt",
            description = "Description",
            template = "Explain {{topic}} in a {{tone}} style.",
            variables = listOf("topic", "tone"),
        )
}
