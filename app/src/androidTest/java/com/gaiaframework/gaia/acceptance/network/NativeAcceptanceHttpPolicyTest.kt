package com.gaiaframework.gaia

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Instant
import java.util.Collections
import java.util.Locale

class NativeAcceptanceHttpPolicyTest {
    @Test
    fun httpExchangesAreFreshAndAuthenticatedWritesAreNotRepeated() =
        runBlocking {
            HttpPolicyFixture().use { fixture ->
                val connection = NativeAcceptanceConnection.create(fixture.origin)

                try {
                    withContext(Dispatchers.IO) {
                        connection.bare.newCall(Request.Builder().url("${fixture.origin}/policy").build()).execute().use {
                            assertEquals(200, it.code)
                            it.body.string()
                        }

                        val request =
                            Request
                                .Builder()
                                .url("${fixture.origin}/api/v1/policy")
                                .post("{}".toRequestBody("application/json".toMediaType()))
                                .build()
                        connection.client.newCall(request).execute().use {
                            assertEquals(200, it.code)
                            it.body.string()
                        }
                    }

                    assertEquals(4, fixture.requests.size)
                    assertTrue("Every HTTP exchange must avoid idle connection reuse", fixture.requests.all { it.connection == "close" })

                    val write = fixture.requests.single { it.path == "/api/v1/policy" }

                    assertEquals("Bearer fixture-access-token", write.authorization)
                    assertEquals("{}", write.body)
                } finally {
                    connection.close()
                }
            }
        }
}

private data class PolicyRequest(
    val path: String,
    val connection: String?,
    val authorization: String?,
    val body: String,
)

/** Real loopback HTTP responses, without providers, production data or microphone/speaker access. */
private class HttpPolicyFixture : Closeable {
    private val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    val origin = "http://127.0.0.1:${server.localPort}"
    val requests = Collections.synchronizedList(mutableListOf<PolicyRequest>())
    private val worker =
        Thread {
            while (!server.isClosed) {
                try {
                    server.accept().use(::serve)
                } catch (error: Exception) {
                    if (!server.isClosed) throw error
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

    private fun serve(socket: Socket) {
        socket.soTimeout = 2_000

        val reader = socket.getInputStream().bufferedReader()
        val path = checkNotNull(reader.readLine()).split(' ')[1]
        val headers = mutableMapOf<String, String>()

        while (true) {
            val line = checkNotNull(reader.readLine())

            if (line.isEmpty()) break
            headers[line.substringBefore(':').lowercase(Locale.ROOT)] = line.substringAfter(':').trim()
        }

        val content = CharArray(headers["content-length"]?.toIntOrNull() ?: 0)
        var offset = 0

        while (offset < content.size) {
            val read = reader.read(content, offset, content.size - offset)

            check(read > 0)
            offset += read
        }
        requests.add(PolicyRequest(path, headers["connection"], headers["authorization"], String(content)))

        val body =
            if (path == "/session") {
                JSONObject()
                    .put("apiBaseUrl", "$origin/api/v1/")
                    .put("accessToken", "fixture-access-token")
                    .put("expiresAt", Instant.now().plusSeconds(3_600).toString())
                    .put("clientId", "gaia-android")
                    .put("redirectUri", "https://acceptance.example.invalid/callback")
                    .toString()
            } else {
                "{}"
            }
        val bytes = body.toByteArray(Charsets.UTF_8)
        socket.getOutputStream().apply {
            write(
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                    .toByteArray(),
            )
            write(bytes)
            flush()
        }
    }

    override fun close() {
        server.close()
        worker.join(1_000)
    }
}
