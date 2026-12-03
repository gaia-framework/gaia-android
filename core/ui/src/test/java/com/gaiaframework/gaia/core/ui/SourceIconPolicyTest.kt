package com.gaiaframework.gaia.core.ui

import io.mockk.every
import io.mockk.mockk
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException

class SourceIconPolicyTest {
    @Test
    fun `public provider URLs retain benign queries and discard fragments`() {
        val url = "https://icons.example.com/site.png?v=3#decoration"

        assertEquals("https://icons.example.com/site.png?v=3", SourceIconPolicy.url(url))
        assertTrue(SourceIconPolicy.allows("https://8.8.8.8/icon.png"))
    }

    @Test
    fun `missing malformed local and credential bearing icons fall back without navigation changes`() {
        val rejected =
            listOf(
                "",
                "http://example.com/icon.png",
                "https://user:password@example.com/icon.png",
                "https://localhost/icon.png",
                "https://192.168.1.1/icon.png",
                "https://[::1]/icon.png",
                "https://2130706433/icon.png",
                "https://example.local/icon.png",
                "https://example.com:8443/icon.png",
                "data:image/png;base64,abc",
                "https://example.com/bad path",
                "https://example.com/icon\n.png",
                "https://example.com/" + "a".repeat(2048),
            )

        rejected.forEach { assertNull(it, SourceIconPolicy.url(it)) }

        listOf(
            "sig",
            "key",
            "access_token",
            "secret",
            "password",
            "signature",
            "credential",
            "api-key",
            "authorization",
            "X-Amz-Date",
            "x-goog-signature",
            "%74oken",
        ).forEach { assertFalse(it, SourceIconPolicy.allows("https://example.com/icon?$it=private")) }
    }

    @Test
    fun `DNS rejects private addresses and mixed public private answers before connecting`() {
        val publicAddress = InetAddress.getByName("8.8.8.8")
        val localAddress = InetAddress.getByName("127.0.0.1")

        assertEquals(listOf(publicAddress), SourceIconPolicy.publicDns(Dns { listOf(publicAddress) }).lookup("icons.example.com"))
        listOf(emptyList(), listOf(localAddress), listOf(publicAddress, localAddress)).forEach { addresses ->
            assertThrows(UnknownHostException::class.java) {
                SourceIconPolicy.publicDns(Dns { addresses }).lookup("icons.example.com")
            }
        }
    }

    @Test
    fun `icon client has no persistent cache cookies redirects or session interceptors`() {
        val client = sourceIconHttpClient()

        assertNull(client.cache)
        assertEquals(CookieJar.NO_COOKIES, client.cookieJar)
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        assertEquals(listOf(SourceIconResponsePolicy), client.interceptors)
        assertTrue(client.networkInterceptors.isEmpty())
    }

    @Test
    fun `redirect nonimage and oversized responses are rejected including unknown lengths`() {
        assertThrows(IOException::class.java) { response(code = 302) }
        assertThrows(IOException::class.java) { response(type = "text/html") }
        assertThrows(IOException::class.java) { response(bytes = ByteArray(SourceIconPolicy.MAX_BYTES.toInt() + 1)) }

        response().use { assertEquals(3, it.body.bytes().size) }

        val unknownLength = mockk<okhttp3.ResponseBody>()
        every { unknownLength.contentType() } returns "image/png".toMediaType()
        every { unknownLength.contentLength() } returns -1
        every { unknownLength.source() } returns okio.Buffer().write(ByteArray(SourceIconPolicy.MAX_BYTES.toInt() + 1))
        every { unknownLength.close() } answers {}

        assertThrows(IOException::class.java) { response(body = unknownLength).use { it.body.bytes() } }
    }

    private fun response(
        code: Int = 200,
        type: String = "image/png",
        bytes: ByteArray = byteArrayOf(1, 2, 3),
        body: okhttp3.ResponseBody? = null,
    ): Response {
        val request = Request.Builder().url("https://icons.example.com/icon.png").build()
        val chain = mockk<Interceptor.Chain>()
        every { chain.request() } returns request
        every { chain.proceed(request) } returns
            Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("Fixture")
                .body(body ?: bytes.toResponseBody(type.toMediaType()))
                .build()

        return SourceIconResponsePolicy.intercept(chain)
    }
}
