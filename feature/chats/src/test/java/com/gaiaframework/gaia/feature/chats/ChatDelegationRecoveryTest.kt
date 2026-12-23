package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ChatDelegationRecoveryTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val repository = mockk<ConversationRepository>()
    private val original = ConversationSummary("chat", "Chat", "model", null, null, false, null, null, null, null)

    @Test
    fun recoveredRunUsesTheSameSourceForTeamAndDelegation() {
        val selected = TeamChoice("pending")
        val state = pendingState().value.copy(agentTeam = selected)
        val run = RunRecovery(Run("root", "chat", RunStatus.RUNNING), 1, emptyList(), null)
        assertEquals(selected, state.withRecoveredRun(run).effectiveTeam)
        val settled = state.copy(delegationSaving = false)
        assertEquals(null, settled.withRecoveredRun(run).effectiveTeam)
        val changed = original.copy(delegationEnabled = true, agentTeam = TeamChoice("new"))
        val updated = settled.copy(conversations = listOf(changed)).withRecoveredRun(run)
        assertEquals(changed.agentTeam, updated.effectiveTeam)
    }

    @Test
    fun `lost policy acknowledgement blocks writes until canonical policy resolves`() =
        runTest(dispatcher.dispatcher) {
            val saved = CompletableDeferred<ConversationSummary>()
            coEvery { repository.updateDelegation("chat", true) } throws IOException("Lost acknowledgement")
            coEvery { repository.conversation("chat") } coAnswers { saved.await() }
            val state = pendingState()
            ChatDelegationUpdater(repository).update(this, state, true)
            runCurrent()
            assertTrue(state.value.delegationRecoveryRequired)
            assertTrue(state.value.runWriteBlocked)
            saved.complete(original.copy(delegationEnabled = true))
            runCurrent()
            assertFalse(state.value.runWriteBlocked)
            assertFalse(state.value.delegationRecoveryRequired)
            assertEquals(true, state.value.delegationEnabled)
            assertTrue(
                state.value.conversations
                    .single()
                    .delegationEnabled,
            )
        }

    @Test
    fun `failed canonical recovery preserves the guard across navigation and retries without another policy PUT`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.updateDelegation("chat", true) } throws IOException("Lost acknowledgement")
            coEvery { repository.conversation("chat") } throws IOException("Offline")
            val state = pendingState()
            val updater = ChatDelegationUpdater(repository)
            updater.update(this, state, true)
            runCurrent()
            assertTrue(state.value.runWriteBlocked)
            assertNotNull(state.value.errorMessage)
            val restored = updater.restore(ChatsUiState(selectedConversationId = "chat"))
            assertTrue(restored.delegationRecoveryRequired)
            assertTrue(restored.runWriteBlocked)
            coEvery { repository.conversation("chat") } returns original
            updater.recover(this, state)
            runCurrent()
            assertEquals(false, state.value.delegationEnabled)
            assertFalse(state.value.runWriteBlocked)
            coVerify(exactly = 1) { repository.updateDelegation("chat", true) }
            coVerify(exactly = 2) { repository.conversation("chat") }
        }

    private fun pendingState() =
        MutableStateFlow(
            ChatsUiState(
                selectedConversationId = "chat",
                conversations = listOf(original),
                delegationEnabled = true,
                delegationSaving = true,
            ),
        )
}
