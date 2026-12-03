package com.gaiaframework.gaia.core.data.store

import androidx.datastore.core.DataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ProtoVoiceApprovalDecisionStoreTest {
    @Test
    fun concurrentClaimsAreAtomicIndependentPerRunAndSurviveReopening() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val file = File(context.cacheDir, "voice-decision-acceptance-${UUID.randomUUID()}.pb")
            val firstJob = SupervisorJob()
            val first = store(file, CoroutineScope(firstJob + Dispatchers.IO))

            try {
                val claims = (1..10).map { async { first.claim("run-a", "approval-a") } }.awaitAll()

                assertEquals(1, claims.count { it })
                assertTrue(first.claim("run-b", "approval-b"))
                first.clear("run-a", "obsolete")
                assertEquals("approval-a", first.pending("run-a"))
            } finally {
                firstJob.cancelAndJoin()
            }

            val restoredJob = SupervisorJob()
            val restored = store(file, CoroutineScope(restoredJob + Dispatchers.IO))

            try {
                assertFalse(restored.claim("run-a", "approval-a"))
                assertEquals("approval-b", restored.pending("run-b"))
                restored.clear("run-a", "approval-a")
                assertNull(restored.pending("run-a"))
                assertEquals("approval-b", restored.pending("run-b"))
            } finally {
                restoredJob.cancelAndJoin()
                file.delete()
            }
        }

    private fun store(
        file: File,
        scope: CoroutineScope,
    ) = ProtoVoiceApprovalDecisionStore(
        DataStoreFactory.create(serializer = GaiaStateSerializer, scope = scope, produceFile = { file }),
    )
}
