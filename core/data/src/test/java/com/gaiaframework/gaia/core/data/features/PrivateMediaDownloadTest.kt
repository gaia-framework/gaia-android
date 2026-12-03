package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.GoogleDownloadLink
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

class PrivateMediaDownloadTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `safe GET recovers an interrupted reused connection without replaying mutations`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("first"))
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
                server.enqueue(MockResponse().setBody("recovered"))
                val client = OkHttpClient()
                val request = Request.Builder().url(server.url("/original")).build()
                downloadPrivateMedia(client, request, temporary.newFile())
                val recovered = temporary.newFile()
                downloadPrivateMedia(client, request, recovered)
                assertEquals("recovered", recovered.readText())
                assertEquals(3, server.requestCount)
                val mutation = request.newBuilder().delete().build()
                assertTrue(runCatching { downloadPrivateMedia(client, mutation, temporary.newFile()) }.isFailure)
                assertEquals(3, server.requestCount)
            }
        }

    @Test fun `HTTP errors are never retried even with immediate Retry After`() =
        runBlocking {
            for (status in listOf(408, 421, 429, 503)) {
                MockWebServer().use { server ->
                    server.enqueue(MockResponse().setResponseCode(status).setHeader("Retry-After", "0"))
                    server.enqueue(MockResponse().setBody("must not retry"))
                    val request = Request.Builder().url(server.url("/original")).build()
                    assertTrue(runCatching { downloadPrivateMedia(OkHttpClient(), request, temporary.newFile()) }.isFailure)
                    assertEquals(1, server.requestCount)
                }
            }
        }

    @Test fun `a second interrupted connection fails after one recovery attempt`() =
        runBlocking {
            MockWebServer().use { server ->
                repeat(2) { server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)) }
                val request = Request.Builder().url(server.url("/original")).build()
                assertTrue(runCatching { downloadPrivateMedia(OkHttpClient(), request, temporary.newFile()) }.isFailure)
                assertEquals(2, server.requestCount)
            }
        }

    @Test fun `cancellation stops the recovery call without another retry`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
                val request = Request.Builder().url(server.url("/original")).build()
                val job =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        downloadPrivateMedia(OkHttpClient(), request, temporary.newFile())
                    }
                repeat(2) { assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)) }
                job.cancelAndJoin()
                assertTrue(job.isCancelled)
                assertEquals(2, server.requestCount)
            }
        }

    @Test fun `an interrupted response body is not replayed`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("x".repeat(65536)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
                val request = Request.Builder().url(server.url("/original")).build()
                assertTrue(runCatching { downloadPrivateMedia(OkHttpClient(), request, temporary.newFile()) }.isFailure)
                assertEquals(1, server.requestCount)
            }
        }

    @Test fun `Google download names decode backend UTF8 disposition then sanitize`() {
        assertEquals("fixture_report.txt", googleDownloadFileName("attachment; filename*=UTF-8''fixture%20report.txt"))
        assertEquals("a_b.txt", googleDownloadFileName("attachment; filename*=UTF-8''a+b.txt"))
        assertEquals("report.txt", googleDownloadFileName("attachment; filename=\"report.txt\""))
        assertEquals("google-download.bin", googleDownloadFileName("attachment; filename*=UTF-8''%invalid"))
        assertEquals("private_report.txt", googleDownloadFileName("attachment; filename*=UTF-8''..%2Fprivate%2Freport.txt"))
    }

    @Test fun `explicit export keeps complete original bytes after callback completion`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("original document bytes").setHeader("Content-Type", "text/plain; charset=utf-8"))
                val file = temporary.newFile()
                val metadata = downloadPrivateMedia(OkHttpClient(), Request.Builder().url(server.url("/original")).build(), file)
                assertEquals("text/plain", metadata.mimeType)
                assertEquals("original document bytes", file.readText())
                assertEquals(1, server.requestCount)
                assertEquals(null, server.takeRequest().getHeader("Authorization"))
            }
        }

    @Test fun `redirects are rejected without following another delivery origin`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/other")))
                val file = File(temporary.root, "export.bin")
                val request = Request.Builder().url(server.url("/")).build()
                assertTrue(runCatching { downloadPrivateMedia(OkHttpClient(), request, file) }.isFailure)
                assertEquals(1, server.requestCount)
                assertFalse(file.exists())
            }
        }

    @Test fun `oversized declared content is rejected before creating a file`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("small").setHeader("Content-Length", 600L * 1024 * 1024))
                val file = File(temporary.root, "export.bin")
                val request = Request.Builder().url(server.url("/")).build()
                assertTrue(runCatching { downloadPrivateMedia(OkHttpClient(), request, file) }.isFailure)
                assertFalse(file.exists())
            }
        }

    @Test fun `cancelled export does not retry a pending download`() =
        runBlocking {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
                val file = File(temporary.root, "export.bin")
                val job =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        downloadPrivateMedia(OkHttpClient(), Request.Builder().url(server.url("/")).build(), file)
                    }
                assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
                job.cancelAndJoin()
                assertTrue(job.isCancelled)
                assertEquals(1, server.requestCount)
                assertFalse(file.exists())
            }
        }

    @Test fun `Google links accept only canonical relative opaque download paths`() {
        val id = "aB01_-".repeat(5) + "aB"
        val path = "/integrations/google/downloads/$id"
        assertEquals(id, GoogleDownloadLink.id(path))
        val invalidPaths =
            listOf(
                "https://api.example.test$path",
                "//$path",
                "$path?token=x",
                "$path#x",
                "$path/extra",
                path.replace("aB01", "%61B01"),
                path.dropLast(1),
            )
        for (invalid in invalidPaths) {
            assertEquals(null, GoogleDownloadLink.id(invalid))
        }
        val safe = GoogleDownloadLink.safeFileName("../private\\file\nname.txt")
        assertFalse(safe.contains('/'))
        assertFalse(safe.contains('\\'))
        assertFalse(safe.contains('\n'))
        assertFalse(safe.startsWith('.'))
    }

    @Test fun `Google exports authenticate only the API and reject redirected credentials`() =
        runBlocking {
            MockWebServer().use { api ->
                MockWebServer().use { other ->
                    api.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.url("/stolen")))
                    val client =
                        OkHttpClient
                            .Builder()
                            .addInterceptor { chain ->
                                chain.proceed(
                                    chain
                                        .request()
                                        .newBuilder()
                                        .header("Authorization", "Bearer owner-token")
                                        .build(),
                                )
                            }.build()
                    val request = Request.Builder().url(api.url("/integrations/google/downloads/" + "a".repeat(32))).build()
                    val result = runCatching { downloadPrivateMedia(client, request, temporary.newFile(), GoogleDownloadLink.MAX_BYTES) }
                    assertTrue(result.isFailure)
                    assertEquals("Bearer owner-token", api.takeRequest().getHeader("Authorization"))
                    assertEquals(0, other.requestCount)
                }
            }
        }

    @Test fun `Google ten MiB bound rejects declared and streamed oversized bodies`() =
        runBlocking {
            MockWebServer().use { server ->
                val declared = MockResponse().setBody("small").setHeader("Content-Length", GoogleDownloadLink.MAX_BYTES + 1)
                val streamed = MockResponse().setChunkedBody("x".repeat(GoogleDownloadLink.MAX_BYTES.toInt() + 1), 32 * 1024)
                for (response in listOf(declared, streamed)) {
                    server.enqueue(response)
                    val request = Request.Builder().url(server.url("/integrations/google/downloads/" + "a".repeat(32))).build()
                    val result =
                        runCatching {
                            downloadPrivateMedia(OkHttpClient(), request, temporary.newFile(), GoogleDownloadLink.MAX_BYTES)
                        }
                    assertTrue(result.isFailure)
                }
            }
        }
}
