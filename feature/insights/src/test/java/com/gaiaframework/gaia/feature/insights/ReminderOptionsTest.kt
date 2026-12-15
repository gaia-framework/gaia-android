package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.model.insights.InsightReminder
import com.gaiaframework.gaia.core.model.insights.ReminderTiming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderOptionsTest {
    private val now = Instant.parse("2026-03-07T18:00:00Z")
    private val due = Instant.parse("2026-03-08T16:00:00Z")
    private val valid = LocalDateTime.parse("2026-03-08T10:00")
    private val options = ReminderOptions(now, due, ZoneId.of("America/New_York"), valid)

    @Test fun deadlineMorningUsesAccountZoneAcrossClockChange() {
        assertEquals(due, options.target(ReminderTiming.Deadline))
        assertEquals(due.minusSeconds(900), options.target(ReminderTiming.Before15Minutes))
        assertEquals(due.minusSeconds(3600), options.target(ReminderTiming.Before1Hour))
        assertEquals(Instant.parse("2026-03-08T13:00:00Z"), options.target(ReminderTiming.Morning))
        assertEquals(
            InsightReminder(ReminderTiming.Custom, Instant.parse("2026-03-08T14:00:00Z")),
            options.request(ReminderTiming.Custom),
        )
    }

    @Test fun noDeadlineHasOnlyRelativeAndCustomChoices() {
        val unknown = options.copy(deadline = null)
        assertEquals(listOf(ReminderTiming.In1Hour, ReminderTiming.Custom), unknown.choices)
        assertNull(unknown.request(ReminderTiming.Deadline))
        assertEquals(InsightReminder(ReminderTiming.In1Hour), unknown.request(ReminderTiming.In1Hour))
        assertNull(unknown.copy(custom = valid.plusYears(1)).request(ReminderTiming.Custom))
    }

    @Test fun neverSchedulesAfterDeadlineInPastOrAtAmbiguousTime() {
        val soon = options.copy(now = due.minusSeconds(900))
        assertNull(soon.request(ReminderTiming.Before15Minutes))
        assertNull(soon.request(ReminderTiming.In1Hour))
        assertNull(soon.request(ReminderTiming.Morning))
        assertNull(soon.copy(custom = valid.plusHours(3)).request(ReminderTiming.Custom))
        assertNull(soon.copy(now = due).request(ReminderTiming.Deadline))
        for (clock in listOf("2026-03-08T02:15", "2026-11-01T01:15")) {
            assertNull(options.copy(deadline = null, custom = LocalDateTime.parse(clock)).request(ReminderTiming.Custom))
        }
    }
}
