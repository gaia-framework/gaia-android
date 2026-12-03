package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.model.VoiceCallPage
import com.gaiaframework.gaia.core.model.VoiceCallSummary
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceCallHistoryTest {
    private val repository = mockk<VoiceRepository>()
    private val calls = VoiceCallHistory(repository)

    private fun call(id: String) = VoiceCallSummary(id, "chat", 100, "closed")

    @Test
    fun callWithoutCaptionsIsPagedOnceAndForeignRowsAreRejected() =
        runTest {
            coEvery { repository.sessions("chat", null) } returns VoiceCallPage(listOf(call("silent")), "silent")
            coEvery { repository.sessions("chat", "silent") } returns VoiceCallPage(listOf(call("silent"), call("older")))
            calls.load(this, "chat", false)
            runCurrent()
            calls.load(this, "chat", true)
            runCurrent()
            assertEquals(
                listOf("silent", "older"),
                calls.state.value.calls
                    .map { it.sessionId },
            )
            coEvery { repository.sessions("chat", null) } returns VoiceCallPage(listOf(call("foreign").copy(conversationId = "other")))
            calls.load(this, "chat", false)
            runCurrent()
            assertNotNull(calls.state.value.error)
            assertTrue(
                calls.state.value.calls
                    .none { it.sessionId == "foreign" },
            )
        }

    @Test
    fun navigationCancelsPendingDiscoveryAndLateResponseCannotRestoreOldCalls() =
        runTest {
            val pending = CompletableDeferred<VoiceCallPage>()
            coEvery { repository.sessions("chat", null) } coAnswers { pending.await() }
            calls.load(this, "chat", false)
            runCurrent()
            calls.clear()
            pending.complete(VoiceCallPage(listOf(call("late"))))
            runCurrent()

            assertEquals(VoiceCallHistoryState(), calls.state.value)
        }
}
