package com.gaiaframework.gaia.core.data.features

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageDeliveryUrlPolicyTest {
    @Test
    fun `production rejects HTTP including all fixture hosts`() {
        listOf("localhost", "127.0.0.1", "10.0.2.2", "example.test").forEach { host ->
            assertFalse(ImageDeliveryUrlPolicy.isSafe("http://$host/image".toHttpUrl()))
        }
    }

    @Test
    fun `explicit fixture wiring permits only loopback HTTP`() {
        listOf("localhost", "127.0.0.1", "10.0.2.2").forEach { host ->
            assertTrue(ImageDeliveryUrlPolicy.isSafe("http://$host/image".toHttpUrl(), true))
        }
        assertFalse(ImageDeliveryUrlPolicy.isSafe("http://example.test/image".toHttpUrl(), true))
    }

    @Test
    fun `credentials remain forbidden for HTTPS and fixture URLs`() {
        assertTrue(ImageDeliveryUrlPolicy.isSafe("https://storage.example.test/image".toHttpUrl()))
        listOf("https://user:secret@storage.example.test/image", "http://user:secret@localhost/image").forEach {
            assertFalse(ImageDeliveryUrlPolicy.isSafe(it.toHttpUrl(), true))
        }
    }
}
