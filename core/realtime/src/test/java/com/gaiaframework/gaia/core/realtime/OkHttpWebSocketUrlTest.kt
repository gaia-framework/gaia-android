package com.gaiaframework.gaia.core.realtime

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class OkHttpWebSocketUrlTest {
    @Test
    fun `uses production API origin for OkHttp WebSocket upgrade`() {
        val url =
            "https://api.gaiaframework.com/v1".toHttpUrl()
                .newOkHttpWebSocketUrlBuilder()
                .addPathSegment("session")
                .build()

        assertEquals("https", url.scheme)
        assertEquals("/session", url.encodedPath)
    }

    @Test
    fun `uses development API origin for OkHttp WebSocket upgrade`() {
        val url =
            "https://example.ngrok.app/api/v1/".toHttpUrl()
                .newOkHttpWebSocketUrlBuilder()
                .addPathSegments("realtime/translations")
                .build()

        assertEquals("https", url.scheme)
        assertEquals("example.ngrok.app", url.host)
        assertEquals("/realtime/translations", url.encodedPath)
    }
}
