package com.gaiaframework.gaia.core.network.di

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleIntegrationClientTest {
    @Test
    fun `google canonical requests retain authentication without logging callback path values`() {
        val logged = mutableListOf<String>()
        val logger = HttpLoggingInterceptor { logged.add(it) }.apply { level = HttpLoggingInterceptor.Level.BASIC }
        val source =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    chain.proceed(
                        chain
                            .request()
                            .newBuilder()
                            .header("Authorization", "Bearer fixture")
                            .build(),
                    )
                }.addInterceptor(logger)
                .build()
        val client = NetworkProviders.googleIntegrationHttpClient(source)
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setBody("{}"))
            client
                .newCall(Request.Builder().url(server.url("/integrations/google/oauth/transactions/private-callback-value")).build())
                .execute()
                .use { assertTrue(it.isSuccessful) }
            assertEquals("Bearer fixture", server.takeRequest().getHeader("Authorization"))
            assertTrue(logged.isEmpty())
            assertTrue(source.interceptors.contains(logger))
            assertSame(source.authenticator, client.authenticator)
        } finally {
            server.shutdown()
        }
    }
}
