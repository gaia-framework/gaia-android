package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.allowsInterruption
import com.gaiaframework.gaia.core.network.dto.insights.InsightCatchUpDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightPreferencesDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightPreviewDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightStatusDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightVisitMappingsTest {
    @Test fun separatesOnlyATrailingObjectAndPreservesEveryCharacter() {
        fun preview(body: String) = InsightPreviewDto("p", "Reminder", body, "2099-01-01T00:00:00Z", true).toDomain()

        val prose = "Open a regular chat.\n\nApproval required."
        val raw = "{\n  \"when\": \"tomorrow\", \"steps\": [1, true, null]\n}\n"
        val body = "$prose\n\n$raw"
        assertEquals(raw, preview(body).parametersJson)
        assertEquals(body, preview(body).description)
        val invalid = listOf("""{"x":notJSON}""", """{"x":[01]}""", """{"x":NaN}""", "{broken}", "[]")
        val unsupported = listOf(raw, "$prose\n$raw", "${body}Extra approval") + invalid.map { "$prose\n\n$it" }
        for (other in unsupported) {
            assertEquals(null, preview(other).parametersJson)
            assertEquals(other, preview(other).description)
        }
    }

    @Test fun dateQuestionsDistinguishLegacyServersFromExplicitOptOut() {
        val base =
            """
            {"enabled":true,"paused":false,"revision":7,"level":"balanced","categories":["commitment"],"sources":["learned"],
            "timeZone":"UTC","quietStart":"22:00","quietEnd":"08:00","dailyLimit":3,"voice":false,"personalize":false,
            "model":false,"investigate":false,"toast":true,"push":false,"dailyModelLimit":1}
            """.trimIndent()

        fun preferences(field: String = "") = Json.decodeFromString<InsightPreferencesDto>(base.dropLast(1) + field + "}").toDomain()

        for (legacy in listOf(preferences(), preferences(""","clarifyDates":null"""))) {
            assertEquals(null, legacy.clarifyDates)
            val changes = legacy.copy(voice = true, clarifyDates = true).patch(legacy)
            assertEquals("""{"revision":7,"voice":true}""", changes.toString())
        }
        val off = preferences(""","clarifyDates":false""")
        val on = preferences(""","clarifyDates":true""")
        assertEquals("""{"revision":7,"clarifyDates":true}""", on.patch(off).toString())
        assertEquals("""{"revision":7,"clarifyDates":false}""", off.patch(on).toString())
        assertEquals("""{"revision":7,"paused":true}""", on.copy(paused = true).patch(on).toString())
    }

    private val now = "2026-12-12T12:00:00Z"

    @Test fun controlsOmitLegacyFlagsClearFocusAndGateDelivery() {
        val base =
            """
            {"enabled":true,"paused":false,"revision":7,"level":"balanced","categories":["commitment"],"sources":["learned"],
            "timeZone":"UTC","quietStart":"22:00","quietEnd":"08:00","dailyLimit":3,"voice":false,"personalize":false,
            "model":false,"investigate":false,"toast":true,"push":false}
            """.trimIndent()
        val legacy = Json.decodeFromString<InsightPreferencesDto>(base).toDomain()
        val added = ""","shadow":false,"respectAvailability":false,"reflectOnFeedback":false,"focusUntil":null}"""
        val prefs = Json.decodeFromString<InsightPreferencesDto>(base.dropLast(1) + added).toDomain()
        val until = "2026-12-12T13:00:00Z"
        val focused = prefs.copy(focusUntil = until)
        assertEquals("""{"revision":7}""", focused.patch(legacy).toString())
        assertEquals("""{"revision":7,"focusUntil":"$until"}""", focused.patch(prefs).toString())
        assertEquals("""{"revision":7,"focusUntil":null}""", prefs.patch(focused).toString())
        assertEquals("""{"revision":7,"shadow":true}""", focused.copy(shadow = true).patch(focused).toString())
        val current = InsightStatusDto(true, false, true, null, false, true, now).toDomain()
        assertTrue(current.allowsInterruption(prefs))
        assertTrue(current.copy(serverTime = until).allowsInterruption(focused))
        assertFalse(current.allowsInterruption(focused))
        assertFalse(current.allowsInterruption(prefs.copy(focusUntil = "invalid")))
        assertFalse(current.allowsInterruption(prefs.copy(shadow = true)))
        assertFalse(current.copy(serverShadow = true).allowsInterruption(prefs))
        assertFalse(current.copy(notificationCeiling = 0).allowsInterruption(prefs))
        assertFalse(current.allowsInterruption(prefs.copy(dailyLimit = 0)))
    }

    private val item =
        InsightDto(
            id = "visible",
            revision = 2,
            kind = "commitment",
            title = "Release notes",
            summary = "Follow up",
            why = "Requested",
            classification = "supported",
            state = "active",
            urgent = false,
            read = false,
            createdAt = now,
            verifiedAt = now,
            expiresAt = "2099-01-01T00:00:00Z",
        )

    @Test fun rejectsIncompleteOrMixedSnapshotsBeforeShowingAnAcknowledgement() {
        val batch = InsightCatchUpDto(listOf(item), null, now, "batch", 0)
        val scope = InsightScope()
        assertEquals("batch", batch.toDomain(scope).checkpoint)
        val invalid =
            listOf(
                batch.copy(items = listOf(item, item.copy(id = "a", assistantId = "blue"))),
                batch.copy(items = listOf(item, item.copy(id = "b", projectId = "red"))),
                batch.copy(items = listOf(item, item)),
                batch.copy(items = listOf(item.copy(state = "withdrawn"))),
                batch.copy(items = List(31) { item.copy(id = it.toString()) }),
                batch.copy(remaining = -1),
            )
        invalid.forEach { snapshot ->
            val error = assertThrows(InsightFailure::class.java) { snapshot.toDomain(scope) }
            assertEquals(InsightIssue.Unavailable, error.issue)
        }
    }

    @Test fun anOlderServerDoesNotAdvertiseTheReviewViews() {
        val status =
            Json.decodeFromString<InsightStatusDto>(
                """
            {"available":true,"shadow":false,"running":true,"modelEnabled":false,"actionsEnabled":false,"serverTime":"$now"}
            """,
            )
        assertFalse(status.toDomain().reviewEnabled)
    }
}
