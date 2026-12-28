package com.gaiaframework.code

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeHandoffTest {
    @Test fun hintNeverChoosesTheEndpointOrContainsPrivateData() {
        val client = CodeClient("https://example.invalid/api/v1/") { _, _ -> error("No network request") }
        val hint = requireNotNull(CodeHandoff.parse("t-123", client.handoffBinding))
        assertTrue(hint.matches("https://example.invalid/api/v1"))
        assertFalse(hint.matches("https://other.invalid/api/v1"))
        assertFalse(hint.matches("https://example.invalid/api/v2"))
        assertFalse(hint.matches("http://example.invalid/api/v1"))
        assertFalse(hint.serverBinding.contains("example"))
        assertNull(CodeHandoff.parse("t-123", null))
        assertNull(CodeHandoff.parse("t-123", "https://malicious.invalid"))
        listOf("", "../..", "a#b", "a?name=b", "t/s", "x".repeat(129)).forEach {
            assertNull(CodeHandoff.parse(it, hint.serverBinding))
        }
    }
}
