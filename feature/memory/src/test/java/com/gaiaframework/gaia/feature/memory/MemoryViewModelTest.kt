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
