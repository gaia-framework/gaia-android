package com.gaiaframework.gaia.core.data.features

import android.content.Context
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.dto.MediaDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class ImageDownloadCancellationTest {
    @get:Rule
    val directory = TemporaryFolder()

    @Test
    fun expiredReadReportsAnErrorAndTheSameImageCanBeRequestedAgain() =
        runBlocking {
            val api = mockk<MediaApi>()
            val context = mockk<Context>()
            every { context.cacheDir } returns directory.root
            val repository = NetworkImageMediaRepository(api, OkHttpClient(), context, allowLoopbackHttp = false, readDeadlineMs = 500)
            try {
                coEvery { api.media("image") } coAnswers { awaitCancellation() }
                val expired = runCatching { repository.original("image") }.exceptionOrNull()
                assertTrue("An expired image read must report an ordinary error to the UI: $expired", expired is IOException)

                val nextResponse = IOException("Fixture is offline")
                coEvery { api.media("image") } throws nextResponse
                val retried = runCatching { repository.original("image") }.exceptionOrNull()
                assertTrue(retried is IOException)
                assertEquals(nextResponse.message, retried?.message)
                coVerify(exactly = 2) { api.media("image") }
            } finally {
                repository.clearPrivateState()
            }
        }

    @Test
    fun cancellationLeavesResponseClosingToTheReaderThread() =
        runBlocking {
            val body = GatedBody()
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("image bytes"))
                server.start()
                val context = mockk<Context>()
                every { context.cacheDir } returns directory.root
                val api = mockk<MediaApi>()
                coEvery { api.media("image") } returns
                    MediaDto(
                        "image",
                        "image",
                        "image/png",
                        "image.png",
                        server.url("/image").toString(),
                        "",
                        fileSize = 0,
                        origin = "fixture",
                        status = "ready",
                        createdAt = "",
                        updatedAt = "",
                    )
                val client =
                    OkHttpClient
                        .Builder()
                        .addNetworkInterceptor { chain ->
                            val response = chain.proceed(chain.request())
                            response.newBuilder().body(body.wrap(response.body)).build()
                        }.build()
                val repository = NetworkImageMediaRepository(api, client, context, allowLoopbackHttp = true)
                try {
                    val request = async(Dispatchers.Default) { repository.original("image") }
                    assertTrue("Response reading never started", body.started.await(5, TimeUnit.SECONDS))
                    withTimeout(5_000) { request.cancelAndJoin() }
                    assertTrue(request.isCancelled)
                    body.release.countDown()
                    assertTrue("Reader did not close the body", body.closed.await(5, TimeUnit.SECONDS))
                    assertEquals("Cancellation must not close a concurrently read response", 0, body.foreignCloses.get())
                } finally {
                    body.release.countDown()
                    repository.clearPrivateState()
                    client.dispatcher.executorService.shutdown()
                    client.connectionPool.evictAll()
                }
            }
        }
}

private class GatedBody {
    val started = CountDownLatch(1)
    val release = CountDownLatch(1)
    val closed = CountDownLatch(1)
    val foreignCloses = AtomicInteger()
    private val reader = AtomicReference<Thread>()

    fun wrap(body: ResponseBody): ResponseBody {
        val source =
            object : ForwardingSource(body.source()) {
                override fun read(
                    sink: Buffer,
                    byteCount: Long,
                ): Long {
                    reader.compareAndSet(null, Thread.currentThread())
                    started.countDown()
                    check(release.await(5, TimeUnit.SECONDS)) { "Test did not release the reader" }
                    return super.read(sink, byteCount)
                }

                override fun close() {
                    if (reader.get() !== Thread.currentThread()) foreignCloses.incrementAndGet()
                    try {
                        super.close()
                    } finally {
                        closed.countDown()
                    }
                }
            }.buffer()
        return object : ResponseBody() {
            override fun contentType() = body.contentType()

            override fun contentLength() = body.contentLength()

            override fun source() = source
        }
    }
}
