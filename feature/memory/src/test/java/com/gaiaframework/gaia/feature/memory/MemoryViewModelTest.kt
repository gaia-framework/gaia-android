package com.gaiaframework.gaia.feature.memory

import com.gaiaframework.gaia.core.domain.features.MemoryRepository
import com.gaiaframework.gaia.core.model.MemoryEntry
import com.gaiaframework.gaia.core.model.MemoryPage
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<MemoryRepository>()

    @Test
    fun `load more uses cursor and removes duplicate entries`() =
        runTest(mainDispatcherRule.dispatcher) {
            val first = memory("one")
            val second = memory("two")
            coEvery { repository.memories(null, null) } returns MemoryPage(listOf(first), 2, "next")
            coEvery { repository.memories(null, "next") } returns MemoryPage(listOf(first, second), 2, null)
            val viewModel = MemoryViewModel(repository) { emptyList() }
            advanceUntilIdle()

            viewModel.onAction(MemoryAction.LoadMore)
            advanceUntilIdle()

            assertEquals(listOf(first, second), viewModel.state.value.items)
            assertEquals(2, viewModel.state.value.total)
            assertNull(viewModel.state.value.nextCursor)
            assertFalse(viewModel.state.value.loading)
        }

    @Test
    fun `pagination stays with the submitted search until another search is submitted`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.memories(null, null) } returns MemoryPage(emptyList(), 0, null)
            coEvery { repository.memories("checklist", null) } returns MemoryPage(listOf(memory("one")), 2, "page2")
            coEvery { repository.memories("checklist", "page2") } returns MemoryPage(listOf(memory("two")), 2, null)
            val model = MemoryViewModel(repository) { emptyList() }
            advanceUntilIdle()
            model.onAction(MemoryAction.SetQuery(" checklist "))
            model.onAction(MemoryAction.Search)
            advanceUntilIdle()
            model.onAction(MemoryAction.SetQuery("new draft"))
            model.onAction(MemoryAction.LoadMore)
            advanceUntilIdle()
            assertEquals("checklist", model.state.value.appliedQuery)
            assertEquals("new draft", model.state.value.query)
            assertEquals(2, model.state.value.items.size)
        }

    @Test
    fun `late search result cannot replace the latest result`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.memories(null, null) } returns MemoryPage(emptyList(), 0, null)
            coEvery { repository.memories("slow", null) } coAnswers {
                kotlinx.coroutines.delay(1000)
                MemoryPage(listOf(memory("old")), 1, null)
            }
            coEvery { repository.memories("fast", null) } returns MemoryPage(listOf(memory("new")), 1, null)
            val model = MemoryViewModel(repository) { emptyList() }
            advanceUntilIdle()
            model.onAction(MemoryAction.SetQuery("slow"))
            model.onAction(MemoryAction.Search)
            testScheduler.runCurrent()
            model.onAction(MemoryAction.SetQuery("fast"))
            model.onAction(MemoryAction.Search)
            advanceUntilIdle()
            assertEquals("fast", model.state.value.appliedQuery)
            assertEquals(listOf(memory("new")), model.state.value.items)
        }

    @Test
    fun `blank edit is rejected before repository mutation`() =
        runTest(mainDispatcherRule.dispatcher) {
            val item = memory("one")
            coEvery { repository.memories(null, null) } returns MemoryPage(listOf(item), 1, null)
            val viewModel = MemoryViewModel(repository) { emptyList() }
            advanceUntilIdle()

            viewModel.onAction(MemoryAction.Edit(item))
            viewModel.onAction(MemoryAction.SetEditText("  "))
            viewModel.onAction(MemoryAction.SaveEdit)

            assertEquals("Memory content cannot be blank.", viewModel.state.value.error)
            coVerify(exactly = 0) { repository.update(any(), any()) }
            viewModel.onAction(MemoryAction.SetEditText("Valid replacement"))
            assertNull(viewModel.state.value.error)
        }

    @Test
    fun `successful edit trims content closes editor and refreshes`() =
        runTest(mainDispatcherRule.dispatcher) {
            val item = memory("one")
            val updated = item.copy(content = "Updated")
            coEvery { repository.memories(null, null) } returnsMany
                listOf(MemoryPage(listOf(item), 1, null), MemoryPage(listOf(updated), 1, null))
            coEvery { repository.update("one", "Updated") } returns updated
            val viewModel = MemoryViewModel(repository) { emptyList() }
            advanceUntilIdle()

            viewModel.onAction(MemoryAction.Edit(item))
            viewModel.onAction(MemoryAction.SetEditText(" Updated "))
            viewModel.onAction(MemoryAction.SaveEdit)
            advanceUntilIdle()

            coVerify(exactly = 1) { repository.update("one", "Updated") }
            assertEquals(listOf(updated), viewModel.state.value.items)
            assertNull(viewModel.state.value.editing)
            assertFalse(viewModel.state.value.busy)
        }

    private fun memory(id: String) =
        MemoryEntry(
            id = id,
            content = "Memory $id",
            summary = null,
            updatedAt = null,
        )
}
