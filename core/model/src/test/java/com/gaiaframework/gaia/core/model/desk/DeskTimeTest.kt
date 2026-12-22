package com.gaiaframework.gaia.core.model.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class DeskTimeTest {
    private val zone = ZoneId.of("America/New_York")

    @Test
    fun pastFarFutureAndAmbiguousTimesAreRejected() {
        val now = Instant.parse("2026-03-01T16:00:00Z")

        fun due(time: String) = followUpDueAt(LocalDateTime.parse(time), zone, now)
        assertEquals(Instant.parse("2026-03-09T18:15:00Z"), due("2026-03-09T14:15"))
        assertNull(due("2026-02-28T11:00"))
        assertNull(due("2026-07-01T11:00"))
        assertNull(due("2026-03-08T02:15"))
        val fall = Instant.parse("2026-10-01T10:00:00Z")
        assertNull(followUpDueAt(LocalDateTime.parse("2026-11-01T01:30"), zone, fall))
    }
}
