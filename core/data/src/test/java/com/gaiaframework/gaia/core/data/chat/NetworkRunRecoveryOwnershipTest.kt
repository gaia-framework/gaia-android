package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.RunRecoveryScheduler
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.dto.RunRecoveryDto
import com.gaiaframework.gaia.core.network.stream.RunEventStreamClient
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

class NetworkRunRecoveryOwnershipTest {
    @Test
    fun `paused cancellation keeps its restoration marker until authoritative terminal recovery`() =
        runTest {
            val api = mockk<GaiaApi>()
            val store = mockk<RunRecoveryStore>()
            val scheduler = mockk<RunRecoveryScheduler>()
            coEvery { store.pendingRunId() } returns "run"
            coEvery { store.setPendingRunId(null) } returns Unit
            coEvery { scheduler.cancel() } returns Unit
            coEvery { api.cancelRun("run", any()) } returns Unit
            coEvery { api.runRecovery("run") } returns RunRecoveryDto("run", "conversation", "running", 2, statusDetail = "cancelling")
            val repository = NetworkRunRepository(api, mockk<RunEventStreamClient>(), store, scheduler)
            repository.requestCancellation("run")
            repository.recovery("run")
            coVerify(exactly = 0) { store.setPendingRunId(any()) }
            coVerify(exactly = 0) { scheduler.cancel() }
            coEvery { api.runRecovery("run") } returns RunRecoveryDto("run", "conversation", "cancelled", 3)
            repository.recovery("run")
            coVerify(exactly = 1) { store.setPendingRunId(null) }
            coVerify(exactly = 1) { scheduler.cancel() }
        }

    @Test
    fun `inspecting or stopping a child does not erase the recoverable parent Run`() =
        runTest {
            val api = mockk<GaiaApi>()
            val store = mockk<RunRecoveryStore>()
            val scheduler = mockk<RunRecoveryScheduler>()
            coEvery { store.pendingRunId() } returns "parent"
            coEvery { api.runRecovery("child") } returns RunRecoveryDto("child", "child-conversation", "completed", 1)
            coEvery { api.cancelRun("child", any()) } returns Unit
            val repository = NetworkRunRepository(api, mockk<RunEventStreamClient>(), store, scheduler)
            repository.recovery("child")
            repository.cancel("child")
            coVerify(exactly = 0) { store.setPendingRunId(any()) }
            coVerify(exactly = 0) { scheduler.cancel() }
        }
}
