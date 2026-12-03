package com.gaiaframework.gaia.core.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSourceLinkPolicyTest {
    @Test
    fun `public http and https observations are navigable`() {
        listOf(
            "https://example.com/page?query=one#section",
            "HTTP://docs.example.com",
            "https://8.8.8.8/",
            "https://[2606:4700:4700::1111]/",
        ).forEach {
            assertTrue(it, WebSourceLinkPolicy.allows(it))
        }
    }

    @Test
    fun `unsafe schemes local destinations and credentials remain inert`() {
        listOf(
            "javascript:alert(1)",
            "intent://example",
            "file:///private",
            "content://data",
            "https://user:password@example.com",
            "http://localhost/",
            "https://localhost./",
            "http://service.local/",
            "http://metadata.google.internal/",
            "http://127.0.0.1/",
            "http://10.0.0.1/",
            "http://192.168.0.1/",
            "http://172.16.0.1/",
            "http://169.254.169.254/",
            "http://100.64.0.1/",
            "http://0177.0.0.1/",
            "http://127.1/",
            "http://2130706433/",
            "http://[::1]/",
            "http://[fc00::1]/",
            "http://[fe80::1]/",
            "http://[::ffff:127.0.0.1]/",
            "//example.com",
            "https://example.com/invalid path",
        ).forEach { assertFalse(it, WebSourceLinkPolicy.allows(it)) }
    }
}
