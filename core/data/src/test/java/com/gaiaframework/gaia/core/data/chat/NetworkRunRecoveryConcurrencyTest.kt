package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.RunRecoveryScheduler
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import com.gaiaframework.gaia.core.model.NewRun
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.dto.CreateRunResponseDto
import com.gaiaframework.gaia.core.network.dto.RunRecoveryDto
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkRunRecoveryConcurrencyTest {
    @Test
    fun `a terminal voice task cannot erase a newer pending chat run`() =
        runBlocking {
            val readStarted = CompletableDeferred<Unit>()
            val permitRead = CompletableDeferred<Unit>()
            val created = CompletableDeferred<Unit>()
            var pending: String? = "old"
            var scheduled = true
            val api = mockk<GaiaApi>()
            coEvery { api.runRecovery("old") } returns RunRecoveryDto("old", "conversation", "completed", 4)
            coEvery { api.createRun(any()) } answers {
                created.complete(Unit)
                CreateRunResponseDto("new", "conversation", "queued")
            }

            val store =
                object : RunRecoveryStore {
                    override suspend fun pendingRunId(): String? {
                        val snapshot = pending
                        readStarted.complete(Unit)
                        permitRead.await()

                        return snapshot
                    }

                    override suspend fun setPendingRunId(runId: String?) {
                        pending = runId
                    }
                }
            val scheduler =
                object : RunRecoveryScheduler {
                    override suspend fun schedule() {
                        scheduled = true
                    }

                    override suspend fun cancel() {
                        scheduled = false
                    }
                }
            val repository = NetworkRunRepository(api, mockk(), store, scheduler)
            withTimeout(5_000) {
                val old = async { repository.recovery("old") }
                readStarted.await()
                val next = async { repository.create(NewRun("conversation", emptyList())) }
                created.await()
                permitRead.complete(Unit)
                old.await()
                next.await()

                assertEquals("new", pending)
                assertTrue(scheduled)
                repository.recovery("old")
                assertEquals("new", pending)
                assertTrue(scheduled)
            }
        }
}
