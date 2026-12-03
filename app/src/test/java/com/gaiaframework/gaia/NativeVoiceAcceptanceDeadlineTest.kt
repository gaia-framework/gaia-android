package com.gaiaframework.gaia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeVoiceAcceptanceDeadlineTest {
    @Test fun stagesShareOneMonotonicLifetime() {
        var now = 0L
        val deadline = NativeVoiceAcceptanceDeadline(120_000) { now }
        assertEquals(30_000, deadline.remaining(30_000))
        now = 100_000
        assertEquals(20_000, deadline.remaining(45_000))
        now = 119_999
        assertEquals(1, deadline.remaining(20_000))
        now = 120_000
        assertTrue(runCatching { deadline.remaining(1) }.isFailure)
    }

    @Test fun repeatedStageQueriesDoNotExtendDeadline() {
        var now = 10L
        val deadline = NativeVoiceAcceptanceDeadline(100) { now }
        now = 100
        repeat(5) { assertEquals(10, deadline.remaining(50)) }
        now = 111
        assertTrue(runCatching { deadline.remaining(1) }.isFailure)
    }
}
