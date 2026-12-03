package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.computers.ComputerRepository
import com.gaiaframework.gaia.core.model.computers.Computer
import com.gaiaframework.gaia.core.model.computers.ComputerInventory
import com.gaiaframework.gaia.core.model.computers.ComputerWorkspace
import com.gaiaframework.gaia.core.model.computers.ComputerWorkspacePage
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ComputerPickerTest {
    @get:Rule val dispatcher = MainDispatcherRule()

    @Test fun `selection follows each fresh observation`() {
        val ready = Computer("id", "First", "ready", "local", null, null, null, null, null)
        val blocked = ready.copy(executionAvailability = "recovery_required")
        val offline = blocked.copy(executionUnavailableReason = "offline")
        assertEquals("offline", offline.displayState)
        assertEquals(false, offline.selectable)
        assertEquals("revoked", blocked.copy(status = "recovery_required", executionUnavailableReason = "revoked").displayState)
        assertEquals("recovery_required", blocked.displayState)
        assertEquals("ready", ready.displayState)
        assertEquals(true, ready.selectable)
    }

    @Test fun `chat desktop can be on a later Computer and workspace page`() = runTest(dispatcher.dispatcher) {
        val repository = mockk<ComputerRepository>()
        val computer = Computer("first", "First", "ready", "local", null, null, null, null, null)
        val first = ComputerInventory(listOf(computer), "next", "first", null, emptyList(), emptyList())
        val second = first.copy(computers = listOf(computer, computer.copy(id = "second")), nextCursor = null)
        val desktop = ComputerWorkspace("desktop", "chat", "running", true, true, true, null, null)

        coEvery { repository.list("chat", null) } returns first
        coEvery { repository.list("chat", "next") } returns second
        coEvery { repository.workspaces("first", null) } returns ComputerWorkspacePage(emptyList(), null)
        val older = ComputerWorkspacePage(listOf(desktop.copy(conversationId = "other")), "older")
        coEvery { repository.workspaces("second", null) } returns older
        coEvery { repository.workspaces("second", "older") } returns ComputerWorkspacePage(listOf(desktop), null)

        var found: String? = null
        ComputerPickerViewModel(repository).findDesktop("chat", null) { found = it }
        advanceUntilIdle()

        assertEquals("desktop", found)
        coVerify(exactly = 1) { repository.workspaces("first", null) }
    }
}
