package com.gaiaframework.gaia.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CodeTaskTextTest {
    @Test fun rendersOnlyBalancedSingleCodeSpans() {
        val summary = formatTaskText("In `defaults.json`, set `weekStartsOn` to `monday`.")
        assertEquals("In defaults.json, set weekStartsOn to monday.", summary.text)
        assertEquals(3, summary.spanStyles.size)
        val source = "Unmatched `file\n```\ncode\n```\n[link](https://example.test)"
        assertEquals(source, formatTaskText(source).text)
    }
}
