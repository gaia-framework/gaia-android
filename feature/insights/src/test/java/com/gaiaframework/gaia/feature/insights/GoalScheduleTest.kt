package com.gaiaframework.gaia.feature.insights

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class GoalScheduleTest {
    @Test fun searchAcceptsCitySpacesButOffersNoOffsetsOrAbbreviations() {
        assertEquals(listOf("America/New_York"), matchingZones(" new york "))
        assertEquals(emptyList<String>(), matchingZones("+04:00"))
        assertEquals("UTC", matchingZones("utc").first())
        assertEquals(false, "EST" in matchingZones(""))
    }

    private val eastern = ZoneId.of("America/New_York")

    @Test fun targetUsesInsightsTimezoneAndRejectsMissingAndAmbiguousHours() {
        val ambiguous = LocalDateTime.parse("2026-11-01T01:30")
        assertEquals("2026-11-01T06:30:00Z", ambiguous.toTarget(eastern, "2026-11-01T06:30:00Z"))
        assertNull(ambiguous.toTarget(eastern, null))
        assertNull(LocalDateTime.parse("2026-03-08T02:30").toTarget(eastern, null))
        assertEquals("2026-03-09T21:00:00Z", LocalDateTime.parse("2026-03-09T17:00").toTarget(eastern, null))
    }
}
