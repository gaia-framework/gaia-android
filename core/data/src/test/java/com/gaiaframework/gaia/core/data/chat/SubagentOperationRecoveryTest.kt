package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.chat.SubagentOperationKind
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.network.SubagentApi
import com.gaiaframework.gaia.core.network.dto.RunDto
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SubagentOperationRecoveryTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val run = """{"id":"turn","conversationId":"private","status":"queued"}"""
    private val worker =
        """{"id":"worker","parentRunId":"parent","rootRunId":"parent","conversationId":"private","state":"open","revision":1}"""

    @Test
    fun `reconstructed repository retries uncertain follow up with original key and clears only after admission`() =
        runBlocking {
            MockWebServer().use { server ->
                val store = SubagentOperationStore(MutableStateFlow("owner|endpoint"))
                val original = repository(server, store)
                server.enqueue(error(503))
                assertTrue(runCatching { original.followUp("worker", "Keep original instruction", "first-key") }.isFailure)
                assertEquals("first-key", server.takeRequest().getHeader("Idempotency-Key"))

                // A newly created inspector/repository proposes another key, but shares the owner-scoped coordinator.
                val recovered = repository(server, store)
                assertEquals("Keep original instruction", recovered.pendingOperation()?.text)
                server.enqueue(MockResponse().setBody(run))
                recovered.followUp("worker", "Keep original instruction", "new-vm-key")
                assertEquals("first-key", server.takeRequest().getHeader("Idempotency-Key"))
                assertNull(recovered.pendingOperation())
            }
        }

    @Test
    fun `captured retry key survives another inspector acknowledgement before late retry`() =
        runBlocking {
            MockWebServer().use { server ->
                val store = SubagentOperationStore(MutableStateFlow("owner|endpoint"))
                val original = repository(server, store)
                server.enqueue(error(503))
                runCatching { original.followUp("worker", "Original", "original-key") }
                server.takeRequest()
                val captured = original.pendingOperation()!!
                assertEquals("original-key", captured.idempotencyKey)

                val anotherInspector = repository(server, store)
                server.enqueue(MockResponse().setBody(run))
                anotherInspector.followUp("worker", "Original", "replacement-key")
                assertEquals("original-key", server.takeRequest().getHeader("Idempotency-Key"))
                assertNull(original.pendingOperation())

                // The pending snapshot still carries the original server admission identity after it is cleared locally.
                server.enqueue(MockResponse().setBody(run))
                val replay = original.followUp(captured.targetId, captured.text, captured.idempotencyKey!!)
                assertEquals("original-key", server.takeRequest().getHeader("Idempotency-Key"))
                assertEquals("turn", replay.id)
                assertNull(original.pendingOperation())
            }
        }

    @Test
    fun `unconfirmed spawn blocks changed target assistant draft name and operation kind before HTTP`() =
        runBlocking {
            MockWebServer().use { server ->
                val store = SubagentOperationStore(MutableStateFlow("owner|endpoint"))
                val repository = repository(server, store)
                server.enqueue(error(503))
                runCatching { repository.spawn("parent", "Research", "specialist", "original", "\uFEFF  Researcher  \uFEFF") }
                server.takeRequest()
                assertEquals(SubagentOperationKind.SPAWN, repository.pendingOperation()?.kind)
                assertEquals("Researcher", repository.pendingOperation()?.name)
                assertTrue(runCatching { repository.spawn("parent", "Research", "specialist", "new", "Other name") }.isFailure)
                assertTrue(runCatching { repository.spawn("another", "Research", "specialist", "new", "Researcher") }.isFailure)
                assertTrue(runCatching { repository.spawn("parent", "Changed", "specialist", "new", "Researcher") }.isFailure)
                assertTrue(runCatching { repository.spawn("parent", "Research", "other", "new", "Researcher") }.isFailure)
                assertTrue(runCatching { repository.followUp("worker", "Research", "new") }.isFailure)
                assertEquals(1, server.requestCount)
                server.enqueue(MockResponse().setBody(worker))
                repository.spawn("parent", "Research", "specialist", "reconstructed", "Researcher")
                val replay = server.takeRequest()
                assertEquals("original", replay.getHeader("Idempotency-Key"))
                assertTrue(replay.body.readUtf8().contains("\"name\":\"Researcher\""))
                assertNull(repository.pendingOperation())
            }
        }

    @Test
    fun `definitive real HTTP rejection permits corrected text and new key`() =
        runBlocking {
            for (status in listOf(400, 413, 422)) {
                MockWebServer().use { server ->
                    val repository = repository(server, SubagentOperationStore(MutableStateFlow("owner")))
                    server.enqueue(error(status))
                    val failure = runCatching { repository.followUp("worker", "Rejected instruction", "rejected") }.exceptionOrNull()
                    assertEquals(status, (failure as GaiaServiceException).statusCode)
                    server.takeRequest()
                    assertNull(repository.pendingOperation())
                    server.enqueue(MockResponse().setBody(run))
                    repository.followUp("worker", "Corrected instruction", "corrected")
                    assertEquals("corrected", server.takeRequest().getHeader("Idempotency-Key"))
                }
            }
        }

    @Test
    fun `uncertain and explicitly retryable real HTTP responses retain original intent`() =
        runBlocking {
            val responses =
                listOf(
                    error(408),
                    error(409),
                    error(429),
                    error(500),
                    error(503),
                    error(422, "\"retryable\":true"),
                    error(400, "\"details\":{\"retryable\":true}"),
                )
            for (response in responses) {
                MockWebServer().use { server ->
                    val repository = repository(server, SubagentOperationStore(MutableStateFlow("owner")))
                    server.enqueue(response)
                    assertTrue(runCatching { repository.followUp("worker", "Original", "original") }.isFailure)
                    server.takeRequest()
                    assertNotNull(repository.pendingOperation())
                    assertTrue(runCatching { repository.followUp("other-worker", "Changed", "new") }.isFailure)
                    assertEquals(1, server.requestCount)
                    server.enqueue(MockResponse().setBody(run))
                    repository.followUp("worker", "Original", "replacement")
                    assertEquals("original", server.takeRequest().getHeader("Idempotency-Key"))
                }
            }
        }

    @Test
    fun `definite closed parent retires pending assignment but conflict remains uncertain`() =
        runBlocking {
            for (code in listOf("parent_run_closed", "subagent_parent_closed", "idempotency_conflict")) {
                MockWebServer().use { server ->
                    val repository = repository(server, SubagentOperationStore(MutableStateFlow("owner")))
                    server.enqueue(error(503))
                    runCatching { repository.followUpForParent("worker", "Original", "original", "old-parent") }
                    server.takeRequest()
                    server.enqueue(error(409, "\"code\":\"$code\""))
                    runCatching { repository.followUpForParent("worker", "Original", "retry", "old-parent") }
                    assertEquals("original", server.takeRequest().getHeader("Idempotency-Key"))
                    if (code == "idempotency_conflict") {
                        assertNotNull(repository.pendingOperation())
                    } else {
                        assertNull(repository.pendingOperation())
                        server.enqueue(MockResponse().setBody(run))
                        repository.followUpForParent("worker", "Next", "new-key", "new-parent")
                        val admitted = server.takeRequest()
                        assertEquals("new-key", admitted.getHeader("Idempotency-Key"))
                        assertTrue(admitted.body.readUtf8().contains("new-parent"))
                    }
                }
            }
        }

    @Test
    fun `late acknowledgement from previous authorization cannot clear newer owner operation`() =
        runTest {
            val scope = MutableStateFlow<String?>("owner-A|endpoint")
            val store = SubagentOperationStore(scope)
            val api = mockk<SubagentApi>()
            val oldResult = CompletableDeferred<RunDto>()
            coEvery { api.followUp("old", any(), any()) } coAnswers { oldResult.await() }
            coEvery { api.followUp("new", any(), any()) } throws IOException("Uncertain response")
            val repository = NetworkSubagentRepository(api, store)
            val old = async { repository.followUp("old", "First owner", "old-key") }
            runCurrent()
            scope.value = "owner-B|endpoint"
            assertNull(repository.pendingOperation())
            runCatching { repository.followUp("new", "Second owner", "new-key") }
            oldResult.complete(RunDto("old-turn", "private", "queued"))
            old.await()
            assertEquals("new", repository.pendingOperation()?.targetId)
            scope.value = null
            assertNull(repository.pendingOperation())
            assertTrue(runCatching { repository.followUp("new", "Signed out", "key") }.isFailure)
        }

    @Test
    fun `newer same owner operation survives late acknowledgement of an earlier retry`() =
        runTest {
            val store = SubagentOperationStore(MutableStateFlow("owner"))
            val api = mockk<SubagentApi>()
            val firstResult = CompletableDeferred<RunDto>()
            var attempts = 0
            coEvery { api.followUp("worker", any(), any()) } coAnswers {
                if (++attempts == 1) firstResult.await() else RunDto("turn", "private", "queued")
            }
            coEvery { api.followUp("new", any(), any()) } throws IOException("Uncertain response")
            val repository = NetworkSubagentRepository(api, store)
            val first = async { repository.followUp("worker", "Original", "first-key") }
            runCurrent()
            repository.followUp("worker", "Original", "retry-key")
            runCatching { repository.followUp("new", "Next operation", "next-key") }
            firstResult.complete(RunDto("turn", "private", "queued"))
            first.await()
            assertEquals("Next operation", repository.pendingOperation()?.text)
        }

    @Test
    fun `production scope uses stable authorization session through refresh and endpoint separation`() =
        runTest {
            val auth = MutableStateFlow<AuthSessionState>(AuthSessionState.SignedIn(100, 1, "session"))
            val session = mockk<SessionManager>()
            every { session.state } returns auth
            val configuration = EnvironmentConfiguration("fixture", "https://first/api/v1/", "", "", "", "", "")
            val store = SubagentOperationStore(session, configuration)
            val api = mockk<SubagentApi>()
            coEvery { api.followUp(any(), any(), any()) } throws IOException("Uncertain response")
            val repository = NetworkSubagentRepository(api, store)
            runCatching { repository.followUp("worker", "Original", "key") }
            val beforeRefresh = repository.authorizationScope.first()
            auth.value = AuthSessionState.SignedIn(200, 2, "session")
            assertEquals(beforeRefresh, repository.authorizationScope.first())
            assertEquals("Original", repository.pendingOperation()?.text)
            val otherEndpoint = SubagentOperationStore(session, configuration.copy(apiBaseUrl = "https://second/api/v1"))
            assertTrue(beforeRefresh != otherEndpoint.authorizationScope.first())
            auth.value = AuthSessionState.SignedIn(200, 3, "new-session")
            assertNull(repository.pendingOperation())
        }

    private fun error(
        status: Int,
        extra: String? = null,
    ): MockResponse = MockResponse().setResponseCode(status).setBody("{\"error\":\"Rejected\"${extra?.let { ",$it" }.orEmpty()}}")

    private fun repository(
        server: MockWebServer,
        store: SubagentOperationStore,
    ): NetworkSubagentRepository {
        val api =
            Retrofit
                .Builder()
                .baseUrl(server.url("/api/v1/"))
                .client(OkHttpClient.Builder().retryOnConnectionFailure(false).build())
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(SubagentApi::class.java)
        return NetworkSubagentRepository(api, store)
    }
}
