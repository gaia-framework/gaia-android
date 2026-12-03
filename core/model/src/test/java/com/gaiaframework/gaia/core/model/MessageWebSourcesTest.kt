package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageWebSourcesTest {
    @Test
    fun `observed metadata remains distinct from ordinary links and unknown versions`() {
        val sources = MessageWebSources.fromJson(Json.parseToJsonElement(fixture))!!

        assertEquals(1, sources.version)
        assertEquals("search_result", sources.entries[0].observedKind)
        assertEquals("extracted_page", sources.entries[1].observedKind)
        assertEquals("<script>literal title</script> 🌍 العربية", sources.entries[1].title)
        assertEquals(true, sources.entries[1].citedInAnswer)
        assertNull(sources.entries[0].faviconUrl)
        assertEquals("https://example.com/site.png?v=3", sources.entries[1].faviconUrl)

        assertNull(MessageWebSources.fromJson(Json.parseToJsonElement(fixture.replace("\"version\":1", "\"version\":2"))))
        assertNull(MessageWebSources.fromJson(null))
    }

    @Test
    fun `malformed source entries do not discard the answer or valid observations`() {
        val fixtureWithInvalidEntry = fixture.replace("\"sourceRef\":\"discovered\"", "\"sourceRef\":null")

        assertEquals(
            listOf("opened"),
            MessageWebSources.fromJson(Json.parseToJsonElement(fixtureWithInvalidEntry))?.entries?.map { it.sourceRef },
        )
    }

    private val fixture = """{"version":1,"entries":[
        {"sourceRef":"discovered","toolInvocationId":"search","url":"https://example.com/result",
        "observedKind":"search_result","observedAt":"2026-10-20T12:00:00Z","citedInAnswer":false},
        {"sourceRef":"opened","toolInvocationId":"open","url":"https://example.com/page",
        "title":"<script>literal title</script> 🌍 العربية","faviconUrl":"https://example.com/site.png?v=3","observedKind":"extracted_page",
        "observedAt":"2026-10-20T12:01:00Z","citedInAnswer":true}]}"""
}
