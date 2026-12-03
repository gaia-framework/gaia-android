package com.gaiaframework.gaia.core.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownLinkPolicyTest {
    @Test fun `ordinary web links are allowed`() {
        listOf("https://example.test/guide?q=42#result", "http://localhost:3000", "HTTPS://example.test").forEach {
            assertTrue(it, MarkdownLinkPolicy.allows(it))
        }
    }

    @Test fun `non-web credential and malformed links are inert`() {
        listOf(
            "javascript:alert(1)",
            "intent://example/#Intent;scheme=https;end",
            "file:///data/private",
            "content://private",
            "data:text/html,hello",
            "https://user:password@example.test",
            "//example.test",
            "/relative",
            "https:///missing-host",
            "https://example.test/invalid path",
            "",
        ).forEach { assertFalse(it, MarkdownLinkPolicy.allows(it)) }
    }
}
