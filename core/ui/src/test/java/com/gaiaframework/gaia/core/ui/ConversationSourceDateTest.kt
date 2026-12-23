package com.gaiaframework.gaia.core.ui

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationSourceDateTest {
    @Test
    fun ignoresAbsentMalformedAndLegacyEpochDatesInLinksAndPreview() {
        val missing = listOf(null, "not a date", "1970-01-01T00:00:00.000Z", "1969-12-31T19:00:00-05:00", "1970-01-01T08:00:00+08:00")
        for (withTime in listOf(false, true)) {
            missing.forEach { assertNull(it.conversationSourceDate(withTime)) }
            assertNotNull("2026-12-21T15:00:00-05:00".conversationSourceDate(withTime))
            assertNotNull("1970-01-01T00:00:00.001Z".conversationSourceDate(withTime))
        }
    }
}
