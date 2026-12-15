package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.InsightReliability
import com.gaiaframework.gaia.core.model.insights.InsightResponse
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.network.dto.insights.InsightDto
import com.gaiaframework.gaia.core.network.dto.insights.InsightPreferencesDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class InsightReliabilityTest {
    private val legacy =
        Json
            .decodeFromString<InsightPreferencesDto>(
                """
                {"enabled":true,"paused":false,"revision":7,"level":"balanced","categories":["commitment"],"sources":["learned"],
                "timeZone":"UTC","quietStart":"22:00","quietEnd":"08:00","dailyLimit":3,"voice":false,"personalize":false,
                "model":false,"investigate":false,"toast":true,"push":false}
                """,
            ).toDomain()

    @Test fun onlySupportedServersReceiveCompleteChanges() {
        val defaults = InsightReliability()
        val initial = legacy.copy(reliability = defaults)
        val policy =
            defaults.copy(
                priorities = listOf("Release blockers", "Meetings"),
                criticalCategories = listOf("commitment"),
                reserve = 2,
                bypassCooldown = true,
                criticalSources = listOf("learned"),
                retryMinutes = 20,
                retryLimit = 2,
            )
        assertEquals("""{"revision":7}""", initial.patch(legacy).toString())
        assertEquals("""{"revision":7,"push":true}""", initial.copy(push = true).patch(initial).toString())
        val patch = initial.copy(reliability = policy).patch(initial)
        assertEquals(setOf("revision", "reliability"), patch.keys)
        assertEquals(17, patch.getValue("reliability").jsonObject.size)
        assertEquals(policy, policy.toDto().toDomain())
    }

    @Test fun activityAndEarlierAlertsArePreservedAndExplicitRevocationIsSent() {
        val granted = InsightReliability(planning = true, learnBehavior = true, predictiveAlerts = true)
        val original = legacy.copy(personalize = true, reliability = granted)
        assertEquals(granted, granted.toDto().toDomain())
        val active = original.copy(reliability = granted.copy(reserve = 2))
        val policy = active.patch(original).getValue("reliability").jsonObject
        assertEquals("true", policy["learnBehavior"].toString())
        assertEquals("true", policy["predictiveAlerts"].toString())
        val revoked = original.copy(reliability = granted.copy(learnBehavior = false, predictiveAlerts = false))
        val cleared = revoked.patch(original).getValue("reliability").jsonObject
        assertEquals("false", cleared["learnBehavior"].toString())
        assertEquals("false", cleared["predictiveAlerts"].toString())
    }

    @Test fun suggestionCommandsCarryOnlyScopeRevisionAndChoice() {
        val target = InsightScope(projectId = "test")
        val suggestion = ContinuityChange.Suggestion("proposal", accept = false)
        assertEquals(
            """{"revision":4,"projectId":"test","action":"dismiss_suggestion","id":"proposal"}""",
            suggestion.command(target, 4).toString(),
        )
    }

    @Test fun receiptAndUserResponseHaveDifferentRequirements() {
        val item = InsightDto("id", 3, "commitment", "Test", "", "", "verified", "active", true, true, "", "", "").toDomain()
        assertThrows(InsightFailure::class.java) { item.responseCommand(InsightResponse.Received, null) }
        assertThrows(InsightFailure::class.java) { item.responseCommand(InsightResponse.Protect, "episode") }
        assertEquals(
            """{"revision":3,"action":"received","notificationId":"episode"}""",
            item.responseCommand(InsightResponse.Received, "episode").toString(),
        )
        InsightResponse.entries.filterNot { it == InsightResponse.Received }.forEach { action ->
            assertEquals("""{"revision":3,"action":"${action.key}"}""", item.responseCommand(action, null).toString())
        }
    }
}
