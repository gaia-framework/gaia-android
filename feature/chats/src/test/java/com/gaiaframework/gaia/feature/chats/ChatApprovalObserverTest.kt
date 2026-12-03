package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatApprovalObserverTest {
    @Test
    fun `hidden list and submitting approval states do not poll`() =
        runTest {
            val observer = ChatApprovalObserver()
            val state = MutableStateFlow(pendingState())
            observer.observe(backgroundScope, state, runs) { error("Unexpected recovery") }
            runCurrent()
            advanceTimeBy(10_000)
            observer.setVisible(true)
            state.value = pendingState().copy(showConversationList = true)
            runCurrent()
            advanceTimeBy(10_000)
            state.value = pendingState().copy(approvalSubmitting = true)
            runCurrent()
            advanceTimeBy(10_000)
            runCurrent()
            coVerify(exactly = 0) { runs.recovery(any()) }
        }

    @Test
    fun `slow canonical read is single flight and backgrounding discards even an uncancellable result`() =
        runTest {
            val response = CompletableDeferred<RunRecovery>()
            coEvery { runs.recovery("run") } coAnswers { withContext(NonCancellable) { response.await() } }
            val observer = ChatApprovalObserver()
            val state = MutableStateFlow(pendingState())
            val results = mutableListOf<RunRecovery?>()
            observer.observe(backgroundScope, state, runs, results::add)
            observer.setVisible(true)
            runCurrent()
            advanceTimeBy(30_000)
            runCurrent()
            coVerify(exactly = 1) { runs.recovery("run") }
            observer.setVisible(false)
            runCurrent()
            response.complete(recovery)
            runCurrent()
            assertEquals(emptyList<RunRecovery>(), results)
        }

    @Test
    fun `navigation ownership invalidation discards a late result even when the same approval is reopened`() =
        runTest {
            val response = CompletableDeferred<RunRecovery>()
            coEvery { runs.recovery("run") } coAnswers { withContext(NonCancellable) { response.await() } }
            val observer = ChatApprovalObserver()
            val state = MutableStateFlow(pendingState())
            val results = mutableListOf<RunRecovery?>()
            observer.observe(backgroundScope, state, runs, results::add)
            observer.setVisible(true)
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            observer.invalidate()
            runCurrent()
            response.complete(recovery)
            runCurrent()
            assertEquals(emptyList<RunRecovery>(), results)
            observer.setVisible(false)
            runCurrent()
        }

    @Test
    fun `local decision cancels a late status read without changing the frozen approval`() =
        runTest {
            val response = CompletableDeferred<RunRecovery>()
            coEvery { runs.recovery("run") } coAnswers { withContext(NonCancellable) { response.await() } }
            val observer = ChatApprovalObserver()
            val state = MutableStateFlow(pendingState())
            val results = mutableListOf<RunRecovery?>()
            observer.observe(backgroundScope, state, runs, results::add)
            observer.setVisible(true)
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            state.value = state.value.copy(approvalSubmitting = true)
            runCurrent()
            response.complete(recovery)
            runCurrent()
            assertEquals(emptyList<RunRecovery>(), results)
            assertEquals("approval", state.value.pendingApproval?.approvalRequestId)
        }

    @Test
    fun `mismatched canonical identity fails closed instead of installing a foreign preview`() =
        runTest {
            for (run in listOf(Run("other", "one", RunStatus.COMPLETED), Run("run", "other", RunStatus.COMPLETED))) {
                coEvery { runs.recovery("run") } returns recovery.copy(run = run)
                val observer = ChatApprovalObserver()
                val state = MutableStateFlow(pendingState())
                val results = mutableListOf<RunRecovery?>()
                observer.observe(backgroundScope, state, runs, results::add)
                observer.setVisible(true)
                runCurrent()
                advanceTimeBy(5_000)
                runCurrent()
                assertEquals(listOf<RunRecovery?>(null), results)
                observer.setVisible(false)
                runCurrent()
            }
        }

    private val runs = mockk<RunRepository>()
    private val recovery = RunRecovery(Run("run", "one", RunStatus.COMPLETED), 7, emptyList(), null)

    private fun pendingState() =
        ChatsUiState(
            selectedConversationId = "one",
            activeRunId = "run",
            pendingApproval = PendingRunApproval("approval", "Review synthetic email", syntheticMailApprovalPayload()),
            showConversationList = false,
        )
}
